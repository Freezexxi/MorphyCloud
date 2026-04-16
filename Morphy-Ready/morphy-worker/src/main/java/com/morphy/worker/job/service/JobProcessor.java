package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morphy.worker.job.config.WorkerProperties;
import com.morphy.worker.job.model.JobStatus;
import com.morphy.worker.job.model.JobTicket;
import morphy.runner.MorphyTester;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.BufferedWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class JobProcessor {
  private static final Logger LOG = LoggerFactory.getLogger(JobProcessor.class);
  private static final String SNAPSHOT_FILE_NAME = "temp.mts";
  private static final String SNAPSHOT_META_FILE_NAME = "temp.snapshot.json";
  private static final String CANCEL_MARKER_FILE_NAME = "cancel.requested";
  private static final String DEFAULT_AUTO_RECIPE = "FULL_PIPELINE";
  private static final String DEFAULT_QUEUE_MODE = "WHOLE";

  private static class JobPausedException extends RuntimeException {
    JobPausedException(String message) {
      super(message);
    }
  }

  private static class LeaseHeartbeat implements AutoCloseable {
    private final ScheduledExecutorService scheduler;

    LeaseHeartbeat(ScheduledExecutorService scheduler) {
      this.scheduler = scheduler;
    }

    @Override
    public void close() {
      if (scheduler != null) {
        scheduler.shutdownNow();
      }
    }
  }

  private static class ParallelExecutePlan {
    int startIndex;
    int endIndex;
    int shardIndex;
    int totalShards;
    int shardSize;
    String rootJobId;
    String rootOutputPrefix;
    String runId;
    boolean distributed;
    boolean childTicket;
    boolean rootAutoMode; // true when the originating root job is in AUTO/WHOLE pipeline mode
  }

  private final WorkerProperties properties;
  private final JobLeaseService leaseService;
  private final WorkspaceService workspaceService;
  private final JobStorageService storageService;
  private final JobStatusService statusService;
  private final TicketPublisherService ticketPublisherService;
  private final ObjectMapper objectMapper;

  public JobProcessor(
      WorkerProperties properties,
      JobLeaseService leaseService,
      WorkspaceService workspaceService,
      JobStorageService storageService,
      JobStatusService statusService,
      TicketPublisherService ticketPublisherService,
      ObjectMapper objectMapper) {
    this.properties = properties;
    this.leaseService = leaseService;
    this.workspaceService = workspaceService;
    this.storageService = storageService;
    this.statusService = statusService;
    this.ticketPublisherService = ticketPublisherService;
    this.objectMapper = objectMapper;
  }

  public void process(JobTicket ticket) throws Exception {
    String workerId = properties.getWorkerId();
    if (!leaseService.tryClaim(ticket, workerId)) {
      LOG.warn("event=job.process.claim_unavailable jobId={} workerId={}", ticket.getJobId(), workerId);
      throw new JobClaimUnavailableException(
          "Could not claim lease for jobId=" + ticket.getJobId() + " workerId=" + workerId);
    }

    Path workspace = null;
    ClassLoader originalContextLoader = null;
    URLClassLoader urlClassLoader = null;
    WorkerMorphyRequester requester = new WorkerMorphyRequester();
    MorphyEngineService engine = new MorphyEngineService(requester, objectMapper);
    Path snapshotFile = null;
    JobTicket.JobAction action = null;
    boolean diagnosticsEnabled = isDiagnosticsEnabled(ticket);
    LeaseHeartbeat leaseHeartbeat = null;

    try {
      leaseHeartbeat = startLeaseHeartbeat(ticket, workerId);
      statusService.markRunning(ticket, workerId);
      workspace = workspaceService.createWorkspace(ticket.getJobId());
      downloadUploads(ticket, workspace);

      LOG.info("event=job.process.start_morphy jobId={} workspace={}", ticket.getJobId(), workspace.toAbsolutePath());
      originalContextLoader = Thread.currentThread().getContextClassLoader();

      urlClassLoader = buildClassLoader(workspace);
      Thread.currentThread().setContextClassLoader(urlClassLoader);

      String specClassName = resolveSpecClassName(ticket);
      if (specClassName == null || specClassName.isBlank()) {
        throw new IllegalArgumentException("No SPEC_CLASS upload available.");
      }

      engine.loadSpec(specClassName);
      enforceRequiredMetamorphisms(engine);

      action = ticket.getAction();
      if (action == null) {
        action = JobTicket.JobAction.EXECUTE;
      }

      snapshotFile = workspace.resolve(SNAPSHOT_FILE_NAME);
      if (action == JobTicket.JobAction.EXECUTE) {
        annotateSnapshotPoolSizeIfAvailable(ticket);
      }
      boolean restored = restoreSnapshotIfAny(engine, ticket, snapshotFile);
      if (restored) {
        LOG.info("event=job.process.state_restored jobId={} restoredCount={}", ticket.getJobId(), safeTestSetSize(engine));
      }
      persistCheckpoint(ticket, engine, snapshotFile, "LOAD_SPEC", Map.of(
          "specClassName", specClassName,
          "restoredFromCheckpoint", restored
      ));

      validateJobPayload(action, ticket, engine.getTester());
      ensureNotCancelled(ticket);
      switch (action) {
        case ANALYZE_SPEC -> runAnalyze(engine, ticket, workspace);
        case MAKE_SEEDS -> runMakeSeeds(ticket, engine, snapshotFile);
        case MUTATE -> runMutate(ticket, engine, snapshotFile);
        case CHECK_METAMORPHISMS -> runCheckMetamorphisms(ticket, engine, snapshotFile);
        case FILTER -> runFilters(ticket, engine, snapshotFile);
        case DIRECTED_WALK -> runDirectedWalk(ticket, engine, snapshotFile);
        case RANDOM_WALK -> runRandomWalk(ticket, engine, snapshotFile);
        case RANDOM_TARGET -> runRandomTarget(ticket, engine, snapshotFile);
        case GA_OPTIMIZE_FILTER -> runGAOptimizeFilter(ticket, engine, snapshotFile);
        case GA_OPTIMIZE_WEAKEST_REMOVAL -> runGAOptimizeWeakestRemoval(ticket, engine, snapshotFile);
        case GA_OPTIMIZE_RANDOM_REMOVAL -> runGAOptimizeRandomRemoval(ticket, engine, snapshotFile);
        case GA_OPTIMIZE_STRONGEST_MUTATE -> runGAOptimizeStrongestMutation(ticket, engine, snapshotFile);
        case MEASURE -> runMeasure(ticket, engine, snapshotFile);
        case SAVE_STATE -> runSaveState(ticket, engine, snapshotFile);
        case LOAD_STATE -> runLoadState(ticket, engine, snapshotFile);
        case EXECUTE -> runAutomatic(ticket, engine, snapshotFile);
      }

      persistCheckpoint(ticket, engine, snapshotFile, action.name(), ticket.getParams());
      String logUri = writeWorkerLog(ticket, workerId, requester, workspace.resolve("outputs").resolve("worker.log"), action);
      writeDiagnosticsArtifact(ticket, workerId, workspace, engine, action, null, diagnosticsEnabled);
      uploadArtifacts(ticket, action, workspace, logUri);
      statusService.markDone(ticket, workerId, logUri);
      if (shouldClearCancelMarkerOnFinish(ticket)) {
        clearCancelMarker(ticket);
      }
      LOG.info("event=job.process.done jobId={} workerId={}", ticket.getJobId(), workerId);
    } catch (JobPausedException e) {
      writeDiagnosticsArtifact(ticket, workerId, workspace, engine, action, e, diagnosticsEnabled);
      LOG.info("event=job.process.paused jobId={} workerId={} reason={}", ticket.getJobId(), workerId, e.getMessage());
      statusService.markPaused(ticket, workerId, e.getMessage());
      if (!isParallelDispatchPause(e) && shouldClearCancelMarkerOnFinish(ticket)) {
        clearCancelMarker(ticket);
      }
    } catch (Exception e) {
      writeDiagnosticsArtifact(ticket, workerId, workspace, engine, action, e, diagnosticsEnabled);
      LOG.error("event=job.process.failed jobId={} workerId={} error={}", ticket.getJobId(), workerId, e.getMessage(), e);
      safeMarkFailed(ticket, workerId, e.getMessage());
      throw e;
    } catch (Error e) {
      writeDiagnosticsArtifact(ticket, workerId, workspace, engine, action, e, diagnosticsEnabled);
      LOG.error("event=job.process.failed_fatal jobId={} workerId={} error={}", ticket.getJobId(), workerId, e.toString(), e);
      safeMarkFailed(ticket, workerId, e.toString());
      throw e;
    } finally {
      if (originalContextLoader != null) {
        Thread.currentThread().setContextClassLoader(originalContextLoader);
      }
      if (urlClassLoader != null) {
        urlClassLoader.close();
      }
      requester.cleanup();
      if (leaseHeartbeat != null) {
        leaseHeartbeat.close();
      }
      leaseService.release(ticket, workerId);
      try {
        workspaceService.cleanupWorkspace(workspace);
      } catch (IOException cleanupError) {
        LOG.warn("event=job.workspace.cleanup_failed jobId={} error={}", ticket.getJobId(), cleanupError.getMessage());
      }
    }
  }

  public void markRetryExhausted(JobTicket ticket, int deliveryAttempt, int maxAttempts) {
    try {
      String reason =
          "Retry exhausted: deliveryAttempt="
              + deliveryAttempt
              + ", maxAttempts="
              + maxAttempts;
      statusService.markFailed(ticket, properties.getWorkerId(), reason);
    } catch (Exception e) {
      LOG.warn(
          "event=job.process.retry_exhausted.mark_failed_error jobId={} error={}",
          ticket == null ? null : ticket.getJobId(),
          e.getMessage());
    }
  }

  public void markFatalFailure(JobTicket ticket, Throwable error) {
    if (ticket == null) {
      return;
    }
    String reason = error == null ? "Fatal job error." : error.toString();
    safeMarkFailed(ticket, properties.getWorkerId(), reason);
  }

  private LeaseHeartbeat startLeaseHeartbeat(JobTicket ticket, String workerId) {
    long heartbeatMs = properties.getLeaseHeartbeatMs();
    if (heartbeatMs <= 0) {
      return null;
    }
    ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "morphy-lease-heartbeat");
      t.setDaemon(true);
      return t;
    });
    scheduler.scheduleAtFixedRate(
        () -> {
          try {
            boolean renewed = leaseService.renew(ticket, workerId);
            if (!renewed) {
              LOG.warn(
                  "event=job.lease.renew.unavailable jobId={} workerId={}",
                  ticket == null ? null : ticket.getJobId(),
                  workerId);
            }
          } catch (Exception e) {
            LOG.warn(
                "event=job.lease.renew.error jobId={} workerId={} error={}",
                ticket == null ? null : ticket.getJobId(),
                workerId,
                e.getMessage());
          }
        },
        heartbeatMs,
        heartbeatMs,
        TimeUnit.MILLISECONDS);
    return new LeaseHeartbeat(scheduler);
  }

  private URLClassLoader buildClassLoader(Path workspace) throws IOException {
    Path uploadsDir = workspace.resolve("uploads");
    Path specDir = uploadsDir.resolve("spec");
    Path libDir = uploadsDir.resolve("lib");

    List<URL> urls = new ArrayList<>();
    if (Files.isDirectory(uploadsDir)) {
      urls.add(uploadsDir.toUri().toURL());
      try (var streams = Files.newDirectoryStream(uploadsDir, "*.jar")) {
        for (Path p : streams) {
          if (Files.isRegularFile(p)) {
            urls.add(p.toUri().toURL());
          }
        }
      } catch (Exception ignored) {
        // no root-level jar resources
      }
    }
    if (Files.isDirectory(specDir)) {
      urls.add(specDir.toUri().toURL());
    }
    if (Files.isDirectory(libDir)) {
      urls.add(libDir.toUri().toURL());
      try (var streams = Files.newDirectoryStream(libDir, "*.jar")) {
        for (Path p : streams) {
          if (Files.isRegularFile(p)) {
            urls.add(p.toUri().toURL());
          }
        }
      } catch (Exception ignored) {
        // no jar resources yet
      }
    }

    return new URLClassLoader(urls.toArray(new URL[0]), Thread.currentThread().getContextClassLoader());
  }

  private String resolveSpecClassName(JobTicket ticket) {
    List<JobTicket.Upload> uploads = ticket.getUploads();
    if (uploads == null || uploads.isEmpty()) {
      return null;
    }

    JobTicket.Upload selected = null;
    for (JobTicket.Upload upload : uploads) {
      if (upload.getKind() != JobTicket.UploadKind.SPEC_CLASS) {
        continue;
      }
      if (selected == null || (upload.getFilename() != null && upload.getFilename().contains("TestSpec"))) {
        selected = upload;
      }
    }
    if (selected == null) {
      return null;
    }

    String filename = selected.getFilename();
    if (filename == null) {
      return null;
    }

    String withNoPath = filename;
    int lastSlash = Math.max(withNoPath.lastIndexOf('/'), withNoPath.lastIndexOf('\\'));
    if (lastSlash >= 0) {
      withNoPath = withNoPath.substring(lastSlash + 1);
    }
    if (withNoPath.endsWith(".class")) {
      return withNoPath.substring(0, withNoPath.length() - ".class".length());
    }
    return withNoPath;
  }

  private void downloadUploads(JobTicket ticket, Path workspace) throws IOException {
    List<JobTicket.Upload> uploads = ticket.getUploads();
    if (uploads == null || uploads.isEmpty()) {
      return;
    }

    Path uploadDir = workspace.resolve("uploads");
    Files.createDirectories(uploadDir);
    for (JobTicket.Upload upload : uploads) {
      String gcsUri = upload.getGcsUri();
      if (gcsUri == null || gcsUri.isBlank()) {
        continue;
      }
      String fileName = upload.getFilename();
      if (fileName == null || fileName.isBlank()) {
        fileName = Path.of(GcsPath.parse(gcsUri).object()).getFileName().toString();
      }
      Path targetPath = resolveUploadTargetPath(uploadDir, upload, fileName);
      Files.createDirectories(targetPath.getParent());
      storageService.downloadToPath(gcsUri, targetPath);
    }
  }

  private Path resolveUploadTargetPath(Path uploadDir, JobTicket.Upload upload, String fileName) {
    JobTicket.UploadKind kind = upload == null ? null : upload.getKind();
    if (kind == null) {
      return uploadDir.resolve(fileName);
    }
    return switch (kind) {
      case SPEC_CLASS -> uploadDir.resolve("spec").resolve(fileName);
      case SPEC_JAR -> uploadDir.resolve("lib").resolve(fileName);
      case DATA_CSV, DATA_FILE -> uploadDir.resolve("data").resolve(fileName);
    };
  }

  private boolean restoreSnapshotIfAny(MorphyEngineService engine, JobTicket ticket, Path snapshotFile) {
    String snapshotPrefix = snapshotPrefix(ticket);
    if (snapshotPrefix == null || snapshotPrefix.isBlank()) {
      return false;
    }

    if (!storageService.downloadFromPrefix(snapshotPrefix, SNAPSHOT_FILE_NAME, snapshotFile.toAbsolutePath().toString())) {
      return false;
    }

    if (!Files.exists(snapshotFile) || engine.getTester() == null || engine.getTester().testSet == null) {
      return false;
    }

    try {
      return engine.loadSnapshot(snapshotFile);
    } catch (Exception e) {
      LOG.warn("event=job.process.restore_checkpoint_failed jobId={} error={}", ticket.getJobId(), e.getMessage());
      return false;
    }
  }

  private void annotateSnapshotPoolSizeIfAvailable(JobTicket ticket) {
    String snapshotPrefix = snapshotPrefix(ticket);
    if (snapshotPrefix == null || snapshotPrefix.isBlank()) {
      return;
    }
    try {
      var count = storageService.countJsonArrayItemsFromPrefix(snapshotPrefix, SNAPSHOT_FILE_NAME);
      if (count.isEmpty()) {
        return;
      }
      Map<String, Object> params = ensureParams(ticket);
      params.put("snapshotPoolSize", count.get());
    } catch (Exception ignored) {
      // best effort
    }
  }

  private void runAutomatic(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    String recipeName = strParam(ticket, "recipe", DEFAULT_AUTO_RECIPE);
    List<JobTicket.JobAction> steps = resolveRecipeSteps(recipeName);
    String queueMode = normalizeActionName(strParam(ticket, "queueMode", DEFAULT_QUEUE_MODE));
    String startPhase = normalizeActionName(strParam(ticket, "recipeStartPhase", ""));
    String stopAfterPhase = normalizeActionName(strParam(ticket, "recipeStopAfterPhase", ""));
    boolean adaptive = boolParam(ticket, "adaptive", false);
    int adaptiveMaxCycles = Math.max(0, intParam(ticket, "adaptiveMaxCycles", 0));
    double adaptiveMetricThreshold = doubleParam(ticket, "adaptiveMetricThreshold", 0.0);
    String adaptiveMetricName = strParam(
        ticket,
        "adaptiveMetricName",
        strParam(ticket, "testSetMetricsName", "default"));

    if ("STEP".equals(queueMode)) {
      JobTicket.JobAction targetStep = resolveSingleStepTarget(ticket, steps);
      if (targetStep == null) {
        return;
      }
      ensureNotCancelled(ticket);
      runAutomaticStep(ticket, engine, snapshotFile, targetStep);
      if (hasRemainingRecipeSteps(ticket, steps, targetStep)) {
        throw new JobPausedException("STEP queue mode: waiting for next step message.");
      }
      return;
    }

    boolean started = startPhase.isBlank();
    Double lastMetricValue = null;
    for (JobTicket.JobAction stepAction : steps) {
      ensureNotCancelled(ticket);
      if (!started) {
        if (normalizeActionName(stepAction.name()).equals(startPhase)) {
          started = true;
        } else {
          continue;
        }
      }
      MorphyEngineService.StepResult stepResult = runAutomaticStep(ticket, engine, snapshotFile, stepAction);
      lastMetricValue = extractMeasuredValue(stepResult, lastMetricValue);
      if (!stopAfterPhase.isBlank() && normalizeActionName(stepAction.name()).equals(stopAfterPhase)) {
        break;
      }
    }

    if (adaptive && adaptiveMaxCycles > 0) {
      if (!shouldRunAdaptiveLoop(lastMetricValue, adaptiveMetricThreshold)) {
        appendSkippedIteration(ticket, "ADAPTIVE_LOOP", engine, "Adaptive target reached; no extra cycles.");
        return;
      }
      for (int cycle = 1; cycle <= adaptiveMaxCycles; cycle++) {
        ensureNotCancelled(ticket);
        runAutomaticStep(ticket, engine, snapshotFile, JobTicket.JobAction.MUTATE);
        runAutomaticStep(ticket, engine, snapshotFile, JobTicket.JobAction.FILTER);
        runAutomaticStep(ticket, engine, snapshotFile, JobTicket.JobAction.EXECUTE);
        runAutomaticStep(ticket, engine, snapshotFile, JobTicket.JobAction.CHECK_METAMORPHISMS);
        MorphyEngineService.StepResult measureStep = runMeasureWithMetric(ticket, engine, snapshotFile, adaptiveMetricName);
        lastMetricValue = extractMeasuredValue(measureStep, lastMetricValue);
        if (!shouldRunAdaptiveLoop(lastMetricValue, adaptiveMetricThreshold)) {
          break;
        }
      }
    }
  }

  private List<JobTicket.JobAction> resolveRecipeSteps(String recipeName) {
    String normalized = normalizeActionName(recipeName);
    List<JobTicket.JobAction> base = switch (normalized) {
      case "SEEDONLY" -> List.of(JobTicket.JobAction.MAKE_SEEDS);
      case "MUTATEONLY" -> List.of(JobTicket.JobAction.MUTATE);
      case "MUTATEANDVERIFY" -> List.of(
          JobTicket.JobAction.MAKE_SEEDS,
          JobTicket.JobAction.MUTATE,
          JobTicket.JobAction.EXECUTE,
          JobTicket.JobAction.CHECK_METAMORPHISMS,
          JobTicket.JobAction.MEASURE
      );
      case "EXPLORATIONRANDOMWALK" -> List.of(
          JobTicket.JobAction.MAKE_SEEDS,
          JobTicket.JobAction.RANDOM_WALK,
          JobTicket.JobAction.EXECUTE,
          JobTicket.JobAction.CHECK_METAMORPHISMS,
          JobTicket.JobAction.MEASURE
      );
      case "OPTGAFILTER" -> List.of(
          JobTicket.JobAction.GA_OPTIMIZE_FILTER,
          JobTicket.JobAction.EXECUTE,
          JobTicket.JobAction.CHECK_METAMORPHISMS,
          JobTicket.JobAction.MEASURE
      );
      case "FULLPIPELINE", "" -> List.of(
          JobTicket.JobAction.MAKE_SEEDS,
          JobTicket.JobAction.MUTATE,
          JobTicket.JobAction.FILTER,
          JobTicket.JobAction.EXECUTE,
          JobTicket.JobAction.CHECK_METAMORPHISMS,
          JobTicket.JobAction.MEASURE
      );
      default -> throw new IllegalArgumentException("Unsupported auto recipe: " + recipeName);
    };
    return ensureAutoFinalValidation(base);
  }

  private List<JobTicket.JobAction> ensureAutoFinalValidation(List<JobTicket.JobAction> base) {
    List<JobTicket.JobAction> recipe = new ArrayList<>(base == null ? List.of() : base);
    if (!recipe.contains(JobTicket.JobAction.CHECK_METAMORPHISMS)) {
      recipe.add(JobTicket.JobAction.CHECK_METAMORPHISMS);
    } else {
      recipe.remove(JobTicket.JobAction.CHECK_METAMORPHISMS);
      recipe.add(JobTicket.JobAction.CHECK_METAMORPHISMS);
    }
    return recipe;
  }

  private MorphyEngineService.StepResult runAutomaticStep(
      JobTicket ticket,
      MorphyEngineService engine,
      Path snapshotFile,
      JobTicket.JobAction stepAction) {
    ensureNotCancelled(ticket);
    return switch (stepAction) {
      case MAKE_SEEDS -> {
        runMakeSeeds(ticket, engine, snapshotFile);
        yield null;
      }
      case MUTATE -> {
        runMutate(ticket, engine, snapshotFile);
        yield null;
      }
      case FILTER -> {
        runFilters(ticket, engine, snapshotFile);
        yield null;
      }
      case EXECUTE -> {
        if (isStepAlreadyProcessed(ticket, "EXECUTE", ticket.getParams())) {
          // Parallel AUTO mode: all child shards must finish and the pool merge must be written
          // to GCS before the root can proceed to CHECK_METAMORPHISMS with a complete pool.
          String parallelRunId = strParam(ticket, "parallelExecuteRunId", "");
          boolean wasDistributed = !parallelRunId.isBlank()
              && intParam(ticket, "parallelExecuteTotalShards", 1) > 1;
          boolean rootAutoMode = boolParam(ticket, "parallelExecuteRootAutoMode", false);
          if (wasDistributed && rootAutoMode) {
            if (!storageService.existsInPrefix(
                rootOutputPrefix(ticket), parallelMergeCompleteName(parallelRunId))) {
              throw new JobPausedException(
                  "Waiting for parallel EXECUTE shard merge to complete. runId=" + parallelRunId);
            }
          }
          appendSkippedIteration(ticket, "EXECUTE", engine, "Idempotent duplicate; execute already completed.");
          yield null;
        }
        yield runExecuteChunked(ticket, engine, snapshotFile);
      }
      case CHECK_METAMORPHISMS -> {
        runCheckMetamorphisms(ticket, engine, snapshotFile);
        yield null;
      }
      case MEASURE -> runMeasureWithMetric(ticket, engine, snapshotFile, strParam(ticket, "testSetMetricsName", "default"));
      case RANDOM_WALK -> {
        runRandomWalk(ticket, engine, snapshotFile);
        yield null;
      }
      case GA_OPTIMIZE_FILTER -> {
        runGAOptimizeFilter(ticket, engine, snapshotFile);
        yield null;
      }
      default -> throw new IllegalArgumentException("Unsupported step in auto recipe: " + stepAction);
    };
  }

  private MorphyEngineService.StepResult runMeasureWithMetric(
      JobTicket ticket,
      MorphyEngineService engine,
      Path snapshotFile,
      String metricName) {
    if (isStepAlreadyProcessed(ticket, "MEASURE", Map.of("testSetMetricsName", metricName))) {
      appendSkippedIteration(ticket, "MEASURE", engine, "Idempotent duplicate; measure already completed.");
      return null;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runMeasure(metricName);
    enforceStepTimeout(ticket, "MEASURE", startedAt);
    recordIteration(ticket, "MEASURE", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "MEASURE", Map.of("testSetMetricsName", metricName));
    markStepProcessed(ticket, "MEASURE", Map.of("testSetMetricsName", metricName), step == null ? null : step.summary());
    return step;
  }

  private boolean shouldRunAdaptiveLoop(Double metricValue, double threshold) {
    if (metricValue == null) {
      return true;
    }
    return metricValue < threshold;
  }

  private Double extractMeasuredValue(MorphyEngineService.StepResult step, Double defaultValue) {
    if (step == null || step.details() == null) {
      return defaultValue;
    }
    Object value = step.details().get("value");
    if (value == null) {
      return defaultValue;
    }
    try {
      return Double.parseDouble(String.valueOf(value));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private void validateJobPayload(JobTicket.JobAction action, JobTicket ticket, MorphyTester tester) {
    boolean hasSeedMakers = tester != null && tester.seedMakers != null && !tester.seedMakers.isEmpty();
    boolean hasDatamorphisms = tester != null && tester.datamorphisms != null && !tester.datamorphisms.isEmpty();
    boolean hasMetamorphisms = tester != null && tester.metamorphisms != null && !tester.metamorphisms.isEmpty();
    boolean hasTestSetFilters = tester != null && tester.testSetFilters != null && !tester.testSetFilters.isEmpty();
    boolean hasTestSetMetrics = tester != null && tester.testSetMetrics != null && !tester.testSetMetrics.isEmpty();
    boolean hasTestCaseMetrics = tester != null && tester.testCaseMetrics != null && !tester.testCaseMetrics.isEmpty();
    boolean hasExecutor = tester != null && tester.testExecuter != null;
    switch (action) {
      case ANALYZE_SPEC -> {
        // No required inputs.
      }
      case MAKE_SEEDS -> {
        validateListParamOrThrow(ticket, "seedMakers", false);
        if (!hasSeedMakers) {
          throw new IllegalArgumentException("Spec has no @MakeSeed methods.");
        }
      }
      case MUTATE -> {
        validateListParamOrThrow(ticket, "datamorphisms", false);
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        if (!listParam(ticket, "datamorphisms").isEmpty()) {
          validateMutationStrategy(ticket);
        }
      }
      case FILTER -> {
        validateListParamOrThrow(ticket, "testSetFilters", false);
        if (!hasTestSetFilters) {
          throw new IllegalArgumentException("Spec has no @TestSetFilter methods.");
        }
      }
      case CHECK_METAMORPHISMS -> {
        validateListParamOrThrow(ticket, "metamorphisms", false);
        if (!hasMetamorphisms) {
          throw new IllegalArgumentException("Spec has no @Metamorphism methods.");
        }
      }
      case DIRECTED_WALK -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        validateListParamOrThrow(ticket, "walkMethods", true);
      }
      case RANDOM_WALK -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        validateListParamOrThrow(ticket, "walkMethods", true);
        validatePositiveIntParam(ticket, "steps", 1);
        validatePositiveIntParam(ticket, "numStartPoints", 1);
      }
      case RANDOM_TARGET -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        validatePositiveIntParam(ticket, "numPairs", 1);
        validateRequiredStringParam(ticket, "midMethodName", false);
      }
      case GA_OPTIMIZE_FILTER -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        if (!hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods.");
        }
        validateListParamOrThrow(ticket, "datamorphisms", false);
        validatePositiveIntParam(ticket, "steps", 1);
        validatePositiveIntParam(ticket, "mutantRatio", 1);
        validateNonNegativeDoubleParam(ticket, "fitnessChangeRate", 0.0);
      }
      case GA_OPTIMIZE_WEAKEST_REMOVAL -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        if (!hasTestCaseMetrics) {
          throw new IllegalArgumentException("Spec has no @TestCaseMetric methods.");
        }
        if (!hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods.");
        }
        validateListParamOrThrow(ticket, "datamorphisms", false);
        validatePositiveIntParam(ticket, "steps", 1);
        validatePositiveIntParam(ticket, "mutantRatio", 1);
        validatePositiveIntParam(ticket, "removeRatio", 1);
        validateNonNegativeDoubleParam(ticket, "fitnessChangeRate", 0.0);
      }
      case GA_OPTIMIZE_RANDOM_REMOVAL -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        if (!hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods.");
        }
        validateListParamOrThrow(ticket, "datamorphisms", false);
        validatePositiveIntParam(ticket, "steps", 1);
        validatePositiveIntParam(ticket, "mutantRatio", 1);
        validatePositiveIntParam(ticket, "removeRatio", 1);
        validateNonNegativeDoubleParam(ticket, "fitnessChangeRate", 0.0);
      }
      case GA_OPTIMIZE_STRONGEST_MUTATE -> {
        if (!hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods.");
        }
        if (!hasTestCaseMetrics) {
          throw new IllegalArgumentException("Spec has no @TestCaseMetric methods.");
        }
        if (!hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods.");
        }
        validateListParamOrThrow(ticket, "datamorphisms", false);
        validatePositiveIntParam(ticket, "steps", 1);
        validatePositiveIntParam(ticket, "mutantRatio", 1);
        validatePositiveIntParam(ticket, "removeRatio", 1);
        validateNonNegativeDoubleParam(ticket, "fitnessChangeRate", 0.0);
      }
      case MEASURE -> {
        validateRequiredStringParam(ticket, "testSetMetricsName", true);
        if (!hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods.");
        }
        String metric = strParam(ticket, "testSetMetricsName", "default");
        if (!hasMetricNamed(metric, tester.testSetMetrics)) {
          throw new IllegalArgumentException("Unknown test set metric: " + metric);
        }
      }
      case SAVE_STATE -> {
      }
      case LOAD_STATE -> {
        if (ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
          throw new IllegalArgumentException("Load state action requires outputPrefix.");
        }
      }
      case EXECUTE -> {
        List<JobTicket.JobAction> recipeSteps = resolveRecipeSteps(strParam(ticket, "recipe", DEFAULT_AUTO_RECIPE));
        if (recipeSteps.contains(JobTicket.JobAction.EXECUTE) && !hasExecutor) {
          throw new IllegalArgumentException("Spec has no @TestExecuter method.");
        }
        if (recipeSteps.contains(JobTicket.JobAction.MAKE_SEEDS) && !hasSeedMakers) {
          throw new IllegalArgumentException("Spec has no @MakeSeed methods for selected recipe.");
        }
        if ((recipeSteps.contains(JobTicket.JobAction.MUTATE)
            || recipeSteps.contains(JobTicket.JobAction.RANDOM_WALK)
            || recipeSteps.contains(JobTicket.JobAction.GA_OPTIMIZE_FILTER))
            && !hasDatamorphisms) {
          throw new IllegalArgumentException("Spec has no @Datamorphism methods for selected recipe.");
        }
        if (recipeSteps.contains(JobTicket.JobAction.FILTER) && !hasTestSetFilters) {
          throw new IllegalArgumentException("Spec has no @TestSetFilter methods for selected recipe.");
        }
        if (!hasMetamorphisms) {
          throw new IllegalArgumentException("Spec has no @Metamorphism methods. Auto mode requires metamorphism validation.");
        }
        if (recipeSteps.contains(JobTicket.JobAction.MEASURE) && !hasTestSetMetrics) {
          throw new IllegalArgumentException("Spec has no @TestSetMetric methods for selected recipe.");
        }
        validateListParamOrThrow(ticket, "seedMakers", false);
        validateListParamOrThrow(ticket, "datamorphisms", false);
        validateListParamOrThrow(ticket, "testSetFilters", false);
        validateListParamOrThrow(ticket, "metamorphisms", false);
        if (!listParam(ticket, "datamorphisms").isEmpty()) {
          validateMutationStrategy(ticket);
        }
      }
    }
  }

  private boolean hasMetricNamed(String metricName, List<java.lang.reflect.Method> methods) {
    if (metricName == null || metricName.isBlank() || methods == null) {
      return false;
    }
    return methods.stream().map(java.lang.reflect.Method::getName).anyMatch(metricName::equals);
  }

  private void validateMutationStrategy(JobTicket ticket) {
    String strategy = strParam(ticket, "strategy", "1stOrderComplete");
    String normalized = normalizeStrategyName(strategy);
    boolean supported =
        "firstorder".equals(normalized)
            || "firstordercomplete".equals(normalized)
            || "1storder".equals(normalized)
            || "1stordercomplete".equals(normalized)
            || "combination".equals(normalized)
            || "combinationcomplete".equals(normalized)
            || "permutation".equals(normalized)
            || "permutationcomplete".equals(normalized)
            || "directedwalk".equals(normalized)
            || "randomwalk".equals(normalized)
            || "randomtarget".equals(normalized)
            || "gaoptimizefilter".equals(normalized)
            || "gaoptimizerandomremoval".equals(normalized)
            || "gaoptimizeweakestremoval".equals(normalized)
            || "gaoptimizestrongestmutate".equals(normalized);
    if (!supported) {
      throw new IllegalArgumentException("Unsupported strategy: " + strategy);
    }
  }

  private void validateListParamOrThrow(JobTicket ticket, String key, boolean required) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      if (required) {
        throw new IllegalArgumentException("Missing required parameter: " + key);
      }
      return;
    }
    Object value = params.get(key);
    if (!(value instanceof List<?>)) {
      throw new IllegalArgumentException("Invalid parameter type for " + key + ": expected list.");
    }
  }

  private void validateRequiredStringParam(JobTicket ticket, String key, boolean required) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      if (required) {
        throw new IllegalArgumentException("Missing required parameter: " + key);
      }
      return;
    }
    Object value = params.get(key);
    if (!(value instanceof String) || String.valueOf(value).isBlank()) {
      throw new IllegalArgumentException("Invalid parameter type for " + key + ": expected non-empty string.");
    }
  }

  private void validatePositiveIntParam(JobTicket ticket, String key, int minimum) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return;
    }
    Object value = params.get(key);
    if (value == null) {
      throw new IllegalArgumentException("Invalid parameter value for " + key + ": null");
    }
    try {
      int parsed = Integer.parseInt(String.valueOf(value));
      if (parsed < minimum) {
        throw new IllegalArgumentException("Invalid parameter value for " + key + ": minimum is " + minimum);
      }
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid parameter type for " + key + ": expected integer.");
    }
  }

  private void validateNonNegativeDoubleParam(JobTicket ticket, String key, double minimum) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return;
    }
    Object value = params.get(key);
    if (value == null) {
      throw new IllegalArgumentException("Invalid parameter value for " + key + ": null");
    }
    try {
      double parsed = Double.parseDouble(String.valueOf(value));
      if (parsed < minimum) {
        throw new IllegalArgumentException("Invalid parameter value for " + key + ": minimum is " + minimum);
      }
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid parameter type for " + key + ": expected number.");
    }
  }

  private void runMutate(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> datamorphisms = listParam(ticket, "datamorphisms");
    if (datamorphisms.isEmpty()) {
      appendSkippedIteration(ticket, "MUTATE", engine, "No datamorphisms.");
      return;
    }
    if (!enforceMutateProjectionLimit(ticket, engine, datamorphisms)) {
      return;
    }
    if (isStepAlreadyProcessed(ticket, "MUTATE", ticket.getParams())) {
      appendSkippedIteration(ticket, "MUTATE", engine, "Idempotent duplicate; mutate already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = runStrategyByParams(ticket, engine);
    enforceStepTimeout(ticket, "MUTATE", startedAt);
    recordIteration(ticket, step.action(), engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "MUTATE", ticket.getParams());
    markStepProcessed(ticket, "MUTATE", ticket.getParams(), step == null ? null : step.summary());
  }

  private boolean enforceMutateProjectionLimit(
      JobTicket ticket,
      MorphyEngineService engine,
      List<String> datamorphisms) {
    int maxLimit = properties.getMaxPoolSize();
    if (maxLimit <= 0) {
      return true;
    }
    int current = safeTestSetSize(engine);
    if (current > maxLimit) {
      appendSkippedIteration(
          ticket,
          "MUTATE",
          engine,
          "Pool size limit exceeded before MUTATE: size=" + current + ", limit=" + maxLimit
              + ". Clear snapshot or reduce run scope.");
      return false;
    }

    String strategy = normalizeStrategyName(strParam(ticket, "strategy", "1stOrderComplete"));
    int iterations = Math.max(1, intParam(ticket, "iterations", 1));
    int dmCount = datamorphisms == null ? 0 : datamorphisms.size();
    long projected = estimateMutateProjectedSize(current, dmCount, iterations, strategy, maxLimit);
    if (projected > maxLimit) {
      appendSkippedIteration(
          ticket,
          "MUTATE",
          engine,
          "Projected pool size too large for MUTATE: current=" + current
              + ", projected≈" + projected
              + ", limit=" + maxLimit
              + ", strategy=" + strategy
              + ", iterations=" + iterations
              + ", datamorphisms=" + dmCount
              + ". Reduce iterations/datamorphisms or start from a smaller snapshot.");
      return false;
    }
    return true;
  }

  private long estimateMutateProjectedSize(
      int current,
      int dmCount,
      int iterations,
      String strategy,
      int maxLimit) {
    long projected = Math.max(0, current);
    if (dmCount <= 0) {
      return projected;
    }
    if ("firstorder".equals(strategy)
        || "firstordercomplete".equals(strategy)
        || "1storder".equals(strategy)
        || "1stordercomplete".equals(strategy)) {
      for (int i = 0; i < iterations; i++) {
        long growth = projected * dmCount;
        projected = projected + growth;
        if (projected > (long) maxLimit * 4L) {
          return projected;
        }
      }
      return projected;
    }
    // Unknown/high-order strategies can explode faster than first-order.
    return Long.MAX_VALUE / 4L;
  }

  private void runFilters(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> testSetFilters = listParam(ticket, "testSetFilters");
    if (testSetFilters.isEmpty()) {
      appendSkippedIteration(ticket, "FILTER", engine, "No test-set filters.");
      return;
    }
    if (isStepAlreadyProcessed(ticket, "FILTER", Map.of("testSetFilters", testSetFilters))) {
      appendSkippedIteration(ticket, "FILTER", engine, "Idempotent duplicate; filter already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runFilters(testSetFilters);
    enforceStepTimeout(ticket, "FILTER", startedAt);
    recordIteration(ticket, "FILTER", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "FILTER", Map.of("testSetFilters", testSetFilters));
    markStepProcessed(ticket, "FILTER", Map.of("testSetFilters", testSetFilters), step == null ? null : step.summary());
  }

  private void runMakeSeeds(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> seedMakers = listParam(ticket, "seedMakers");
    if (seedMakers.isEmpty()) {
      appendSkippedIteration(ticket, "MAKE_SEEDS", engine, "No seed makers.");
      return;
    }
    if (isStepAlreadyProcessed(ticket, "MAKE_SEEDS", Map.of("seedMakers", seedMakers))) {
      appendSkippedIteration(ticket, "MAKE_SEEDS", engine, "Idempotent duplicate; make seeds already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runMakeSeed(seedMakers);
    enforceStepTimeout(ticket, "MAKE_SEEDS", startedAt);
    recordIteration(ticket, "MAKE_SEEDS", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "MAKE_SEEDS", Map.of("seedMakers", seedMakers));
    markStepProcessed(ticket, "MAKE_SEEDS", Map.of("seedMakers", seedMakers), step == null ? null : step.summary());
  }

  private void runDirectedWalk(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> walkMethods = listParam(ticket, "walkMethods");
    if (walkMethods.isEmpty()) {
      appendSkippedIteration(ticket, "DIRECTED_WALK", engine, "No directed-walk methods.");
      return;
    }
    if (isStepAlreadyProcessed(ticket, "DIRECTED_WALK", Map.of("walkMethods", walkMethods))) {
      appendSkippedIteration(ticket, "DIRECTED_WALK", engine, "Idempotent duplicate; directed walk already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runDirectedWalk(walkMethods);
    enforceStepTimeout(ticket, "DIRECTED_WALK", startedAt);
    recordIteration(ticket, "DIRECTED_WALK", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "DIRECTED_WALK", Map.of("walkMethods", walkMethods));
    markStepProcessed(ticket, "DIRECTED_WALK", Map.of("walkMethods", walkMethods), step == null ? null : step.summary());
  }

  private void runRandomWalk(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> walkMethods = listParam(ticket, "walkMethods");
    if (walkMethods.isEmpty()) {
      appendSkippedIteration(ticket, "RANDOM_WALK", engine, "No walk methods.");
      return;
    }
    if (isStepAlreadyProcessed(ticket, "RANDOM_WALK", ticket.getParams())) {
      appendSkippedIteration(ticket, "RANDOM_WALK", engine, "Idempotent duplicate; random walk already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runRandomWalk(walkMethods, intParam(ticket, "steps", 1), intParam(ticket, "numStartPoints", 1));
    enforceStepTimeout(ticket, "RANDOM_WALK", startedAt);
    recordIteration(ticket, "RANDOM_WALK", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "RANDOM_WALK", ticket.getParams());
    markStepProcessed(ticket, "RANDOM_WALK", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runRandomTarget(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (isStepAlreadyProcessed(ticket, "RANDOM_TARGET", ticket.getParams())) {
      appendSkippedIteration(ticket, "RANDOM_TARGET", engine, "Idempotent duplicate; random target already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runRandomTarget(intParam(ticket, "numPairs", 1), strParam(ticket, "midMethodName", "mid"));
    enforceStepTimeout(ticket, "RANDOM_TARGET", startedAt);
    recordIteration(ticket, "RANDOM_TARGET", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "RANDOM_TARGET", ticket.getParams());
    markStepProcessed(ticket, "RANDOM_TARGET", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runMeasure(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    String metricName = strParam(ticket, "testSetMetricsName", "default");
    MorphyEngineService.StepResult step = engine.runMeasure(metricName);
    recordIteration(ticket, "MEASURE", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "MEASURE", Map.of("testSetMetricsName", metricName));
    markStepProcessed(ticket, "MEASURE", Map.of("testSetMetricsName", metricName), step == null ? null : step.summary());
  }

  private void runSaveState(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    persistCheckpoint(ticket, engine, snapshotFile, "SAVE_STATE", ticket.getParams());
    if (ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      appendSkippedIteration(ticket, "SAVE_STATE", engine, "No outputPrefix configured.");
      return;
    }
    List<String> produced = new ArrayList<>();
    produced.add("saved:" + SNAPSHOT_FILE_NAME);
    MorphyEngineService.StepResult step = new MorphyEngineService.StepResult(
        "SAVE_STATE",
        safeTestSetSize(engine),
        safeTestSetSize(engine),
        "State snapshot persisted.",
        produced,
        List.of(),
        Map.of("snapshot", SNAPSHOT_FILE_NAME)
    );
    recordIteration(ticket, "SAVE_STATE", engine, step);
    markStepProcessed(ticket, "SAVE_STATE", ticket.getParams(), step.summary());
  }

  private void runLoadState(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (restoreSnapshotIfAny(engine, ticket, snapshotFile)) {
      MorphyEngineService.StepResult step = new MorphyEngineService.StepResult(
          "LOAD_STATE",
          safeTestSetSize(engine),
          safeTestSetSize(engine),
          "Restored snapshot from output.");
      recordIteration(ticket, "LOAD_STATE", engine, step);
      persistCheckpoint(ticket, engine, snapshotFile, "LOAD_STATE", ticket.getParams());
      markStepProcessed(ticket, "LOAD_STATE", ticket.getParams(), step.summary());
      return;
    }
    appendSkippedIteration(ticket, "LOAD_STATE", engine, "No snapshot found to load.");
  }

  private void runGAOptimizeFilter(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (isStepAlreadyProcessed(ticket, "GA_OPTIMIZE_FILTER", ticket.getParams())) {
      appendSkippedIteration(ticket, "GA_OPTIMIZE_FILTER", engine, "Idempotent duplicate; GA optimize filter already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runGAOptimizeFilter(
        listParam(ticket, "datamorphisms"),
        listParam(ticket, "seedMakers"),
        listParam(ticket, "testSetFilters"),
        strParam(ticket, "testSetMetricsName", "default"),
        intParam(ticket, "steps", 1),
        intParam(ticket, "mutantRatio", 1),
        doubleParam(ticket, "fitnessChangeRate", 0.05)
    );
    enforceStepTimeout(ticket, "GA_OPTIMIZE_FILTER", startedAt);
    recordIteration(ticket, step.action(), engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "GA_OPTIMIZE_FILTER", ticket.getParams());
    markStepProcessed(ticket, "GA_OPTIMIZE_FILTER", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runGAOptimizeWeakestRemoval(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (isStepAlreadyProcessed(ticket, "GA_OPTIMIZE_WEAKEST_REMOVAL", ticket.getParams())) {
      appendSkippedIteration(ticket, "GA_OPTIMIZE_WEAKEST_REMOVAL", engine, "Idempotent duplicate; GA optimize weakest removal already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runGAOptimizeWeakestRemoval(
        listParam(ticket, "datamorphisms"),
        listParam(ticket, "seedMakers"),
        strParam(ticket, "testCaseMetricsName", "default"),
        strParam(ticket, "testSetMetricsName", "default"),
        intParam(ticket, "steps", 1),
        intParam(ticket, "mutantRatio", 1),
        intParam(ticket, "removeRatio", 1),
        doubleParam(ticket, "fitnessChangeRate", 0.05)
    );
    enforceStepTimeout(ticket, "GA_OPTIMIZE_WEAKEST_REMOVAL", startedAt);
    recordIteration(ticket, step.action(), engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "GA_OPTIMIZE_WEAKEST_REMOVAL", ticket.getParams());
    markStepProcessed(ticket, "GA_OPTIMIZE_WEAKEST_REMOVAL", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runGAOptimizeRandomRemoval(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (isStepAlreadyProcessed(ticket, "GA_OPTIMIZE_RANDOM_REMOVAL", ticket.getParams())) {
      appendSkippedIteration(ticket, "GA_OPTIMIZE_RANDOM_REMOVAL", engine, "Idempotent duplicate; GA optimize random removal already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runGAOptimizeRandomRemoval(
        listParam(ticket, "datamorphisms"),
        listParam(ticket, "seedMakers"),
        strParam(ticket, "testSetMetricsName", "default"),
        intParam(ticket, "steps", 1),
        intParam(ticket, "mutantRatio", 1),
        intParam(ticket, "removeRatio", 1),
        doubleParam(ticket, "fitnessChangeRate", 0.05)
    );
    enforceStepTimeout(ticket, "GA_OPTIMIZE_RANDOM_REMOVAL", startedAt);
    recordIteration(ticket, step.action(), engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "GA_OPTIMIZE_RANDOM_REMOVAL", ticket.getParams());
    markStepProcessed(ticket, "GA_OPTIMIZE_RANDOM_REMOVAL", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runGAOptimizeStrongestMutation(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    if (isStepAlreadyProcessed(ticket, "GA_OPTIMIZE_STRONGEST_MUTATE", ticket.getParams())) {
      appendSkippedIteration(ticket, "GA_OPTIMIZE_STRONGEST_MUTATE", engine, "Idempotent duplicate; GA optimize strongest mutate already completed.");
      return;
    }
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runGAOptimizeStrongestMutation(
        listParam(ticket, "datamorphisms"),
        listParam(ticket, "seedMakers"),
        strParam(ticket, "testCaseMetricsName", "default"),
        strParam(ticket, "testSetMetricsName", "default"),
        intParam(ticket, "steps", 1),
        intParam(ticket, "mutantRatio", 1),
        intParam(ticket, "removeRatio", 1),
        doubleParam(ticket, "fitnessChangeRate", 0.05)
    );
    enforceStepTimeout(ticket, "GA_OPTIMIZE_STRONGEST_MUTATE", startedAt);
    recordIteration(ticket, step.action(), engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "GA_OPTIMIZE_STRONGEST_MUTATE", ticket.getParams());
    markStepProcessed(ticket, "GA_OPTIMIZE_STRONGEST_MUTATE", ticket.getParams(), step == null ? null : step.summary());
  }

  private void runCheckMetamorphisms(JobTicket ticket, MorphyEngineService engine, Path snapshotFile) {
    List<String> metamorphisms = listParam(ticket, "metamorphisms");
    if (metamorphisms.isEmpty()) {
      MorphyTester tester = engine == null ? null : engine.getTester();
      if (tester != null && tester.metamorphisms != null) {
        metamorphisms = tester.metamorphisms.stream()
            .map(Method::getName)
            .collect(Collectors.toList());
      }
    }
    if (metamorphisms.isEmpty()) {
      appendSkippedIteration(ticket, "CHECK_METAMORPHISMS", engine, "No metamorphisms.");
      return;
    }
    if (!enforcePoolLimitForPhase(ticket, engine, "CHECK_METAMORPHISMS")) {
      return;
    }
    // Intentionally allow re-running metamorphism checks in manual workflows.
    long startedAt = System.currentTimeMillis();
    MorphyEngineService.StepResult step = engine.runMetamorphisms(metamorphisms);
    enforceStepTimeout(ticket, "CHECK_METAMORPHISMS", startedAt);
    recordIteration(ticket, "CHECK_METAMORPHISMS", engine, step);
    persistCheckpoint(ticket, engine, snapshotFile, "CHECK_METAMORPHISMS", Map.of("metamorphisms", metamorphisms));
    markStepProcessed(ticket, "CHECK_METAMORPHISMS", Map.of("metamorphisms", metamorphisms), step == null ? null : step.summary());
  }

  private MorphyEngineService.StepResult runExecuteChunked(
      JobTicket ticket,
      MorphyEngineService engine,
      Path snapshotFile) {
    int total = safeTestSetSize(engine);
    if (total <= 0) {
      MorphyEngineService.StepResult empty = new MorphyEngineService.StepResult(
          "execute",
          0,
          0,
          "execute: 0/0 completed, crashed=0",
          List.of(),
          List.of(),
          Map.of(
              "totalTests", 0,
              "executedCount", 0,
              "crashedCount", 0,
              "chunkCount", 0));
      recordIteration(ticket, "EXECUTE", engine, empty);
      persistCheckpoint(ticket, engine, snapshotFile, "EXECUTE", ticket.getParams());
      markStepProcessed(ticket, "EXECUTE", ticket.getParams(), empty.summary());
      return empty;
    }

    int configuredChunk = properties.getExecuteChunkSize() > 0 ? properties.getExecuteChunkSize() : 50000;
    int chunkSize = intParam(ticket, "executeChunkSize", configuredChunk);
    if (chunkSize <= 0) {
      chunkSize = configuredChunk;
    }
    int startIndex = clampToRange(intParam(ticket, "startIndex", 0), 0, total);
    int endIndex = intParam(ticket, "endIndex", total);
    if (endIndex <= 0 || endIndex > total) {
      endIndex = total;
    }
    if (endIndex < startIndex) {
      endIndex = startIndex;
    }
    ParallelExecutePlan plan = createParallelExecutePlan(ticket, total, startIndex, endIndex, snapshotFile);
    startIndex = plan.startIndex;
    endIndex = plan.endIndex;
    int targetCount = Math.max(0, endIndex - startIndex);

    if (properties.getWarnPoolSize() > 0 && total > properties.getWarnPoolSize()) {
      LOG.warn(
          "event=job.pool_size.warning jobId={} phase=EXECUTE size={} warnLimit={} chunkSize={} range=[{}, {})",
          ticket == null ? null : ticket.getJobId(),
          total,
          properties.getWarnPoolSize(),
          chunkSize,
          startIndex,
          endIndex);
    }

    long startedAt = System.currentTimeMillis();
    int executedTotal = 0;
    int crashedTotal = 0;
    int chunkCount = 0;
    for (int from = startIndex; from < endIndex; from += chunkSize) {
      ensureNotCancelled(ticket);
      int to = Math.min(endIndex, from + chunkSize);
      MorphyEngineService.StepResult chunkStep = engine.runExecuteRange(from, to);
      chunkCount++;
      Map<String, Object> chunkDetails = chunkStep == null || chunkStep.details() == null
          ? Map.of("chunkIndex", chunkCount, "rangeStartIndex", from, "rangeEndIndexExclusive", to)
          : mergeMaps(chunkStep.details(), Map.of("chunkIndex", chunkCount));
      int chunkExecuted = toInt(chunkDetails.get("executedCount"));
      int chunkCrashed = toInt(chunkDetails.get("crashedCount"));
      executedTotal += Math.max(0, chunkExecuted);
      crashedTotal += Math.max(0, chunkCrashed);
      enforceStepTimeout(ticket, "EXECUTE", startedAt);
    }

    Map<String, Integer> correctnessCounts = collectCorrectnessCounts(engine);
    Map<String, Object> details = new HashMap<>();
    details.put("method", engine.getTester() != null && engine.getTester().testExecuter != null ? engine.getTester().testExecuter.getName() : "unknown");
    details.put("totalTests", total);
    details.put("executedCount", executedTotal);
    details.put("crashedCount", crashedTotal);
    details.put("chunkSize", chunkSize);
    details.put("chunkCount", chunkCount);
    details.put("rangeStartIndex", startIndex);
    details.put("rangeEndIndexExclusive", endIndex);
    details.put("targetRangeCount", targetCount);
    details.put("parallelExecute", plan.distributed);
    details.put("parallelExecuteShardIndex", plan.shardIndex);
    details.put("parallelExecuteTotalShards", plan.totalShards);
    details.put("parallelExecuteRunId", plan.runId);
    details.put("parallelExecuteRootJobId", plan.rootJobId);
    details.putAll(correctnessCounts);
    MorphyEngineService.StepResult aggregate = new MorphyEngineService.StepResult(
        "execute",
        total,
        total,
        "execute: " + executedTotal + "/" + targetCount + " completed, crashed=" + crashedTotal
            + " (chunked, chunks=" + chunkCount + ", range=[" + startIndex + "," + endIndex + "))",
        List.of(),
        List.of(),
        details);
    recordIteration(ticket, "EXECUTE", engine, aggregate);
    persistCheckpoint(ticket, engine, snapshotFile, "EXECUTE", ticket.getParams());
    markStepProcessed(ticket, "EXECUTE", ticket.getParams(), aggregate.summary());

    if (plan.distributed) {
      writeParallelShardResult(ticket, aggregate, plan);
      // All shards (root shard 0 and children) upload their post-execute snapshot to a
      // shard-specific GCS location so mergeChildSnapshotsIntoRoot can read every shard.
      uploadShardCheckpoint(ticket, plan, snapshotFile);
      boolean finalized = tryFinalizeParallelRoot(ticket, plan);
      if (!plan.childTicket && !finalized) {
        throw new JobPausedException(
            "Parallel EXECUTE shards dispatched. Root shard finished; waiting for remaining shards.");
      }
    }
    return aggregate;
  }

  private ParallelExecutePlan createParallelExecutePlan(
      JobTicket ticket,
      int total,
      int requestedStartIndex,
      int requestedEndIndex,
      Path snapshotFile) {
    ParallelExecutePlan plan = new ParallelExecutePlan();
    plan.startIndex = requestedStartIndex;
    plan.endIndex = requestedEndIndex;
    plan.rootJobId = strParam(ticket, "parallelExecuteRootJobId", ticket.getJobId());
    plan.rootOutputPrefix = rootOutputPrefix(ticket);
    plan.runId = strParam(ticket, "parallelExecuteRunId", "run-" + plan.rootJobId);
    plan.childTicket = boolParam(ticket, "parallelExecuteChild", false);
    plan.shardIndex = Math.max(0, intParam(ticket, "parallelExecuteShardIndex", plan.childTicket ? 0 : 0));
    plan.totalShards = Math.max(1, intParam(ticket, "parallelExecuteTotalShards", 1));
    plan.shardSize =
        Math.max(
            1,
            intParam(
                ticket,
                "parallelExecuteShardSize",
                properties.getParallelExecuteShardSize() > 0
                    ? properties.getParallelExecuteShardSize()
                    : 100000));

    if (plan.childTicket) {
      plan.distributed = true;
      plan.rootAutoMode = boolParam(ticket, "parallelExecuteRootAutoMode", false);
      return plan;
    }

    if (!properties.isParallelExecuteEnabled()) {
      return plan;
    }
    boolean forceFanout = boolParam(ticket, "parallelExecuteForce", false);
    String queueMode = normalizeActionName(strParam(ticket, "queueMode", DEFAULT_QUEUE_MODE));
    String stepAction = normalizeActionName(strParam(ticket, "stepAction", ""));
    boolean isStepMode = "STEP".equals(queueMode);
    // Block only if this is a STEP ticket explicitly targeting a non-EXECUTE action
    boolean isNonExecuteStep = isStepMode && !stepAction.isBlank() && !"EXECUTE".equals(stepAction);
    if (!forceFanout && isNonExecuteStep) {
      return plan;
    }
    int threshold = Math.max(1, properties.getParallelExecuteThreshold());
    int requestedCount = Math.max(0, requestedEndIndex - requestedStartIndex);
    if (requestedCount <= threshold || requestedCount <= plan.shardSize) {
      return plan;
    }

    int totalShards = (requestedCount + plan.shardSize - 1) / plan.shardSize;
    if (totalShards <= 1) {
      return plan;
    }

    plan.distributed = true;
    plan.rootAutoMode = !isStepMode; // true for WHOLE/AUTO pipeline, false for manual STEP mode
    plan.totalShards = totalShards;
    plan.shardIndex = 0;
    plan.startIndex = requestedStartIndex;
    plan.endIndex = Math.min(requestedEndIndex, requestedStartIndex + plan.shardSize);
    ensureParams(ticket).put("parallelExecuteTotalShards", totalShards);
    ensureParams(ticket).put("parallelExecuteShardIndex", 0);
    ensureParams(ticket).put("parallelExecuteRunId", plan.runId);
    ensureParams(ticket).put("parallelExecuteRootJobId", plan.rootJobId);
    ensureParams(ticket).put("parallelExecuteShardSize", plan.shardSize);
    ensureParams(ticket).put("parallelExecuteChild", false);
    ensureParams(ticket).put("parallelExecuteRootAutoMode", plan.rootAutoMode);
    ensureParams(ticket).put("lockKey", ticket.getJobId());

    // Dry-run: write plan to GCS and skip actual dispatch (useful for cloud debugging)
    if (boolParam(ticket, "parallelExecuteDryRun", false)) {
      writeParallelDryRunPlan(ticket, plan, requestedStartIndex, requestedEndIndex, total);
      plan.distributed = false;
      LOG.info(
          "event=job.parallel.dry_run rootJobId={} runId={} totalShards={} poolSize={} — DRY RUN: plan written to GCS, no shards published",
          plan.rootJobId, plan.runId, totalShards, total);
      return plan;
    }

    publishParallelChildTickets(ticket, requestedStartIndex, requestedEndIndex, total, plan, snapshotFile);
    return plan;
  }

  private void publishParallelChildTickets(
      JobTicket rootTicket,
      int requestedStartIndex,
      int requestedEndIndex,
      int total,
      ParallelExecutePlan plan,
      Path snapshotFile) {
    // In AUTO mode the checkpoint has never been uploaded to GCS yet (no uploadArtifacts was
    // called), so upload it now so every child shard can download the post-FILTER pool.
    if (plan.rootAutoMode && snapshotFile != null && Files.exists(snapshotFile)) {
      try {
        storageService.uploadToPrefix(plan.rootOutputPrefix, snapshotFile, SNAPSHOT_FILE_NAME);
        LOG.info(
            "event=job.parallel.pre_dispatch.snapshot_uploaded rootJobId={} runId={}",
            rootTicket.getJobId(), plan.runId);
      } catch (Exception e) {
        LOG.warn(
            "event=job.parallel.pre_dispatch.snapshot_upload_failed rootJobId={} runId={} error={}",
            rootTicket.getJobId(), plan.runId, e.getMessage());
      }
    }
    String manifestName = parallelManifestName(plan.runId);
    if (!storageService.createTextIfAbsentInPrefix(
        plan.rootOutputPrefix,
        manifestName,
        buildParallelManifestJson(plan, requestedStartIndex, requestedEndIndex, total),
        "application/json")) {
      return;
    }
    int shardCount = plan.totalShards;
    for (int shard = 1; shard < shardCount; shard++) {
      int shardStart = requestedStartIndex + (shard * plan.shardSize);
      int shardEnd = Math.min(requestedEndIndex, shardStart + plan.shardSize);
      if (shardStart >= shardEnd) {
        continue;
      }
      JobTicket child = buildChildExecuteTicket(rootTicket, plan, shard, shardStart, shardEnd);
      try {
        ticketPublisherService.publish(child);
      } catch (Exception e) {
        throw new RuntimeException(
            "Failed to publish parallel child ticket shard="
                + shard
                + " jobId="
                + child.getJobId()
                + ": "
                + e.getMessage(),
            e);
      }
    }
  }

  private JobTicket buildChildExecuteTicket(
      JobTicket rootTicket,
      ParallelExecutePlan plan,
      int shardIndex,
      int startIndex,
      int endIndexExclusive) {
    JobTicket child = new JobTicket();
    child.setVersion(rootTicket.getVersion());
    child.setCreatedAt(Instant.now());
    child.setPreset(rootTicket.getPreset());
    child.setAction(JobTicket.JobAction.EXECUTE);
    child.setUploads(rootTicket.getUploads());

    String childJobId = plan.rootJobId + "-exec-" + plan.runId + "-s" + shardIndex + "-" + UUID.randomUUID().toString().substring(0, 8);
    child.setJobId(childJobId);

    JobTicket.Execution execution = new JobTicket.Execution();
    if (rootTicket.getExecution() != null) {
      execution.setDiscoveryMode(rootTicket.getExecution().getDiscoveryMode());
      execution.setWorkspacePrefix(rootTicket.getExecution().getWorkspacePrefix());
    }
    execution.setOutputPrefix(parallelChildOutputPrefix(plan.rootOutputPrefix, plan.runId, childJobId));
    child.setExecution(execution);

    Map<String, Object> params = new HashMap<>();
    if (rootTicket.getParams() != null) {
      params.putAll(rootTicket.getParams());
    }
    params.put("parallelExecuteChild", true);
    params.put("parallelExecuteRootJobId", plan.rootJobId);
    params.put("parallelExecuteRunId", plan.runId);
    params.put("parallelExecuteShardIndex", shardIndex);
    params.put("parallelExecuteTotalShards", plan.totalShards);
    params.put("parallelExecuteShardSize", plan.shardSize);
    params.put("parallelExecuteRootAutoMode", plan.rootAutoMode);
    params.put("snapshotPrefix", snapshotPrefix(rootTicket));
    params.put("controlPrefix", rootOutputPrefix(rootTicket));
    params.put("queueMode", "STEP");
    params.put("stepAction", "EXECUTE");
    params.put("startIndex", startIndex);
    params.put("endIndex", endIndexExclusive);
    params.put("lockKey", childJobId);
    String rootIdempotency = strParam(rootTicket, "idempotencyKey", "");
    if (!rootIdempotency.isBlank()) {
      params.put("idempotencyKey", rootIdempotency + ":shard:" + shardIndex);
    }
    child.setParams(params);
    return child;
  }

  private String buildParallelManifestJson(
      ParallelExecutePlan plan,
      int requestedStartIndex,
      int requestedEndIndex,
      int totalTests) {
    try {
      Map<String, Object> payload = new HashMap<>();
      payload.put("version", "1.0");
      payload.put("runId", plan.runId);
      payload.put("rootJobId", plan.rootJobId);
      payload.put("totalShards", plan.totalShards);
      payload.put("shardSize", plan.shardSize);
      payload.put("requestedStartIndex", requestedStartIndex);
      payload.put("requestedEndIndexExclusive", requestedEndIndex);
      payload.put("totalTests", totalTests);
      payload.put("createdAt", Instant.now().toString());
      return objectMapper.writeValueAsString(payload);
    } catch (Exception e) {
      return "{\"version\":\"1.0\"}";
    }
  }

  private void writeParallelShardResult(
      JobTicket ticket,
      MorphyEngineService.StepResult aggregate,
      ParallelExecutePlan plan) {
    if (plan.rootOutputPrefix == null || plan.rootOutputPrefix.isBlank()) {
      return;
    }
    try {
      Map<String, Object> payload = new HashMap<>();
      payload.put("version", "1.0");
      payload.put("runId", plan.runId);
      payload.put("rootJobId", plan.rootJobId);
      payload.put("jobId", ticket.getJobId());
      payload.put("shardIndex", plan.shardIndex);
      payload.put("totalShards", plan.totalShards);
      payload.put("summary", aggregate == null ? null : aggregate.summary());
      payload.put("details", aggregate == null ? Map.of() : aggregate.details());
      payload.put("savedAt", Instant.now().toString());
      storageService.writeTextToPrefix(
          plan.rootOutputPrefix,
          parallelShardSummaryName(plan.runId, plan.shardIndex),
          objectMapper.writeValueAsString(payload),
          "application/json");
      storageService.writeTextToPrefix(
          plan.rootOutputPrefix,
          parallelShardDoneName(plan.runId, plan.shardIndex),
          String.valueOf(Instant.now()),
          "text/plain");
    } catch (Exception e) {
      LOG.warn(
          "event=job.parallel.shard_result.write_failed jobId={} shard={} error={}",
          ticket == null ? null : ticket.getJobId(),
          plan.shardIndex,
          e.getMessage());
    }
  }

  private boolean tryFinalizeParallelRoot(JobTicket ticket, ParallelExecutePlan plan) {
    if (plan.rootOutputPrefix == null || plan.rootOutputPrefix.isBlank() || !plan.distributed) {
      return false;
    }
    for (int shard = 0; shard < plan.totalShards; shard++) {
      if (!storageService.existsInPrefix(plan.rootOutputPrefix, parallelShardDoneName(plan.runId, shard))) {
        return false;
      }
    }
    if (!storageService.createTextIfAbsentInPrefix(
        plan.rootOutputPrefix,
        parallelFinalizeLockName(plan.runId),
        String.valueOf(Instant.now()),
        "text/plain")) {
      return storageService.existsInPrefix(plan.rootOutputPrefix, parallelAggregateName(plan.runId));
    }

    try {
      List<Map<String, Object>> shardSummaries = new ArrayList<>();
      for (int shard = 0; shard < plan.totalShards; shard++) {
        String text =
            storageService
                .readTextFromPrefix(plan.rootOutputPrefix, parallelShardSummaryName(plan.runId, shard))
                .orElse("{}");
        Map<String, Object> parsed = objectMapper.readValue(text, Map.class);
        shardSummaries.add(parsed);
      }
      shardSummaries.sort(Comparator.comparingInt(m -> toInt(m.get("shardIndex"))));
      Map<String, Object> aggregate = aggregateParallelShardPayload(plan, shardSummaries);
      storageService.writeTextToPrefix(
          plan.rootOutputPrefix,
          parallelAggregateName(plan.runId),
          objectMapper.writeValueAsString(aggregate),
          "application/json");

      JobTicket rootTicket = new JobTicket();
      rootTicket.setJobId(plan.rootJobId);
      JobTicket.Execution execution = new JobTicket.Execution();
      execution.setOutputPrefix(plan.rootOutputPrefix);
      rootTicket.setExecution(execution);
      statusService.appendIteration(
          rootTicket,
          "EXECUTE_PARALLEL_AGGREGATE",
          JobStatus.ProcessStatus.SUCCESS,
          "Parallel EXECUTE aggregation completed for " + plan.totalShards + " shards.",
          "Parallel EXECUTE aggregation completed.",
          List.of(),
          List.of(),
          null,
          aggregate);

      if (plan.rootAutoMode) {
        // AUTO pipeline mode: merge all shard snapshots into one pool, write the merge-complete
        // marker, then publish a continuation ticket so the root resumes immediately without
        // waiting for Pub/Sub re-delivery of the original paused message.
        mergeChildSnapshotsIntoRoot(plan, shardSummaries);
        storageService.createTextIfAbsentInPrefix(
            plan.rootOutputPrefix,
            parallelMergeCompleteName(plan.runId),
            Instant.now().toString(),
            "text/plain");
        LOG.info(
            "event=job.parallel.merge.complete rootJobId={} runId={} totalShards={} — publishing continuation ticket",
            plan.rootJobId, plan.runId, plan.totalShards);
        publishContinuationTicket(ticket, plan);
      } else {
        // STEP mode: EXECUTE was the only intended step; mark the root job as done.
        String aggregateUri = toGcsUri(plan.rootOutputPrefix, parallelAggregateName(plan.runId));
        statusService.markDone(rootTicket, properties.getWorkerId(), aggregateUri);
      }
      return true;
    } catch (Exception e) {
      LOG.error(
          "event=job.parallel.finalize.failed rootJobId={} runId={} error={}",
          plan.rootJobId,
          plan.runId,
          e.getMessage(),
          e);
      return false;
    }
  }

  private Map<String, Object> aggregateParallelShardPayload(
      ParallelExecutePlan plan,
      List<Map<String, Object>> shardSummaries) {
    int executed = 0;
    int crashed = 0;
    int pass = 0;
    int fail = 0;
    int total = 0;
    List<Map<String, Object>> shards = new ArrayList<>();
    for (Map<String, Object> shardSummary : shardSummaries) {
      Map<String, Object> details = mapValue(shardSummary.get("details"));
      executed += toInt(details.get("executedCount"));
      crashed += toInt(details.get("crashedCount"));
      pass += toInt(details.get("correctnessPassCount"));
      fail += toInt(details.get("correctnessFailCount"));
      total += toInt(details.get("targetRangeCount"));
      Map<String, Object> shardView = new HashMap<>();
      shardView.put("jobId", shardSummary.get("jobId"));
      shardView.put("shardIndex", shardSummary.get("shardIndex"));
      shardView.put("rangeStartIndex", details.get("rangeStartIndex"));
      shardView.put("rangeEndIndexExclusive", details.get("rangeEndIndexExclusive"));
      shardView.put("executedCount", details.get("executedCount"));
      shardView.put("crashedCount", details.get("crashedCount"));
      shards.add(shardView);
    }
    Map<String, Object> payload = new HashMap<>();
    payload.put("version", "1.0");
    payload.put("runId", plan.runId);
    payload.put("rootJobId", plan.rootJobId);
    payload.put("totalShards", plan.totalShards);
    payload.put("executedCount", executed);
    payload.put("crashedCount", crashed);
    payload.put("correctnessPassCount", pass);
    payload.put("correctnessFailCount", fail);
    payload.put("correctnessPendingCount", Math.max(0, total - pass - fail));
    payload.put("targetRangeCount", total);
    payload.put("phase", "EXECUTE_PARALLEL_AGGREGATE");
    payload.put("summary", "parallel execute: " + executed + "/" + total + " completed, crashed=" + crashed);
    payload.put("shards", shards);
    payload.put("finishedAt", Instant.now().toString());
    return payload;
  }

  private String parallelManifestName(String runId) {
    return "parallel/" + runId + "/manifest.json";
  }

  private String parallelShardSummaryName(String runId, int shardIndex) {
    return "parallel/" + runId + "/shards/shard-" + shardIndex + ".json";
  }

  private String parallelShardDoneName(String runId, int shardIndex) {
    return "parallel/" + runId + "/completed/shard-" + shardIndex + ".done";
  }

  private String parallelFinalizeLockName(String runId) {
    return "parallel/" + runId + "/finalize.lock";
  }

  private String parallelAggregateName(String runId) {
    return "parallel/" + runId + "/aggregate.json";
  }

  private String parallelMergeCompleteName(String runId) {
    return "parallel/" + runId + "/merge-complete.lock";
  }

  // Publishes a continuation ticket so the root job immediately resumes with MEASURE +
  // CHECK_METAMORPHISMS after all parallel EXECUTE shards have been merged. This avoids
  // waiting for Pub/Sub to re-deliver the original paused root message (up to ack deadline).
  // If publishing fails, the merge-complete.lock is already written so the root will still
  // resume correctly on the next Pub/Sub re-delivery.
  private void publishContinuationTicket(JobTicket ticket, ParallelExecutePlan plan) {
    try {
      JobTicket continuation = buildContinuationTicket(ticket, plan);
      String messageId = ticketPublisherService.publish(continuation);
      LOG.info(
          "event=job.parallel.continuation.published rootJobId={} runId={} messageId={}",
          plan.rootJobId, plan.runId, messageId);
    } catch (Exception e) {
      LOG.error(
          "event=job.parallel.continuation.publish_failed rootJobId={} runId={} error={}",
          plan.rootJobId, plan.runId, e.getMessage(), e);
      // Intentionally swallowed: merge-complete.lock is written; root resumes on re-delivery.
    }
  }

  // Builds the continuation ticket that carries the root job's context forward from MEASURE
  // onward. Uses the root jobId so idempotency markers and lease locks apply to the same job.
  private JobTicket buildContinuationTicket(JobTicket ticket, ParallelExecutePlan plan) {
    JobTicket continuation = new JobTicket();
    continuation.setJobId(plan.rootJobId);
    continuation.setVersion(ticket.getVersion());
    continuation.setCreatedAt(Instant.now());
    continuation.setPreset(ticket.getPreset());
    continuation.setAction(JobTicket.JobAction.EXECUTE); // EXECUTE action triggers runAutomatic
    continuation.setUploads(ticket.getUploads());

    JobTicket.Execution execution = new JobTicket.Execution();
    if (ticket.getExecution() != null) {
      execution.setDiscoveryMode(ticket.getExecution().getDiscoveryMode());
      execution.setWorkspacePrefix(ticket.getExecution().getWorkspacePrefix());
    }
    execution.setOutputPrefix(plan.rootOutputPrefix);
    continuation.setExecution(execution);

    Map<String, Object> params = new HashMap<>();
    if (ticket.getParams() != null) {
      params.putAll(ticket.getParams());
    }
    // Strip child-specific execution params that must not carry to the continuation
    params.remove("parallelExecuteChild");
    params.remove("parallelExecuteShardIndex");
    params.remove("startIndex");
    params.remove("endIndex");
    params.remove("stepAction");
    // Continuation runs the full-pipeline AUTO mode starting from MEASURE.
    // ensureAutoFinalValidation places CHECK_METAMORPHISMS after MEASURE, so MEASURE=first step
    // to run means both MEASURE and CHECK_METAMORPHISMS execute in the correct order.
    params.put("queueMode", "WHOLE");
    params.put("recipeStartPhase", "MEASURE");
    params.put("lockKey", plan.rootJobId);
    // Point snapshot + control at root prefix so the merged pool is loaded on startup
    params.put("snapshotPrefix", plan.rootOutputPrefix);
    params.put("controlPrefix", plan.rootOutputPrefix);
    continuation.setParams(params);
    return continuation;
  }

  // GCS prefix where a shard's post-execute checkpoint snapshot is stored.
  // Children use their own outputPrefix; the root shard (shard 0) uses its rootJobId as the key.
  private String parallelShardCheckpointPrefix(String rootOutputPrefix, String runId, String shardJobId) {
    return ensureTrailingSlash(rootOutputPrefix) + "parallel/" + runId + "/shards/" + shardJobId + "/";
  }

  // Upload every shard's post-execute snapshot to its shard-specific GCS location so
  // mergeChildSnapshotsIntoRoot can read all shards. Root uses plan.rootJobId as the key;
  // children use their own jobId (which is recorded in the shard summary for the merge).
  private void uploadShardCheckpoint(JobTicket ticket, ParallelExecutePlan plan, Path snapshotFile) {
    if (snapshotFile == null || !Files.exists(snapshotFile)) {
      return;
    }
    String shardJobId = plan.childTicket ? ticket.getJobId() : plan.rootJobId;
    String shardPrefix = parallelShardCheckpointPrefix(plan.rootOutputPrefix, plan.runId, shardJobId);
    try {
      storageService.uploadToPrefix(shardPrefix, snapshotFile, SNAPSHOT_FILE_NAME);
      LOG.info(
          "event=job.parallel.shard.checkpoint_uploaded jobId={} runId={} shardIndex={} prefix={}",
          ticket.getJobId(), plan.runId, plan.shardIndex, shardPrefix);
    } catch (Exception e) {
      LOG.warn(
          "event=job.parallel.shard.checkpoint_upload_failed jobId={} runId={} shardIndex={} error={}",
          ticket.getJobId(), plan.runId, plan.shardIndex, e.getMessage());
    }
  }

  // For each shard, copy its executed range's correctness+output fields into the base
  // (pre-execute) pool snapshot, producing a single merged snapshot that contains all results.
  // The merged file overwrites rootOutputPrefix/temp.mts so restoreSnapshotIfAny loads it on resume.
  private void mergeChildSnapshotsIntoRoot(
      ParallelExecutePlan plan, List<Map<String, Object>> shardSummaries) {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("morphy-parallel-merge-");

      // Base = root's pre-execute (post-FILTER) snapshot uploaded before child dispatch
      Path baseSnapshot = tempDir.resolve("base.json");
      if (!storageService.downloadFromPrefix(
          plan.rootOutputPrefix, SNAPSHOT_FILE_NAME, baseSnapshot.toAbsolutePath().toString())) {
        LOG.warn(
            "event=job.parallel.merge.base_snapshot_missing rootJobId={} runId={}",
            plan.rootJobId, plan.runId);
        return;
      }
      com.fasterxml.jackson.databind.node.ArrayNode baseArray =
          (com.fasterxml.jackson.databind.node.ArrayNode) objectMapper.readTree(baseSnapshot.toFile());

      // Apply each shard's execution results into the base
      for (Map<String, Object> shardSummary : shardSummaries) {
        int shardIndex = toInt(shardSummary.get("shardIndex"));
        Map<String, Object> details = mapValue(shardSummary.get("details"));
        int shardStart = toInt(details.get("rangeStartIndex"));
        int shardEnd = toInt(details.get("rangeEndIndexExclusive"));
        // Shard 0 is the root; all others are children whose jobId is in the summary
        String shardJobId = shardIndex == 0
            ? plan.rootJobId
            : String.valueOf(shardSummary.get("jobId"));

        String checkpointPrefix = parallelShardCheckpointPrefix(plan.rootOutputPrefix, plan.runId, shardJobId);
        Path shardSnapshot = tempDir.resolve("shard-" + shardIndex + ".json");
        if (!storageService.downloadFromPrefix(
            checkpointPrefix, SNAPSHOT_FILE_NAME, shardSnapshot.toAbsolutePath().toString())) {
          LOG.warn(
              "event=job.parallel.merge.shard_snapshot_missing rootJobId={} runId={} shardIndex={}",
              plan.rootJobId, plan.runId, shardIndex);
          continue;
        }

        com.fasterxml.jackson.databind.JsonNode shardNode = objectMapper.readTree(shardSnapshot.toFile());
        if (!shardNode.isArray()) {
          continue;
        }
        for (int i = shardStart; i < shardEnd && i < shardNode.size() && i < baseArray.size(); i++) {
          com.fasterxml.jackson.databind.JsonNode shardTc = shardNode.get(i);
          com.fasterxml.jackson.databind.node.ObjectNode baseTc =
              (com.fasterxml.jackson.databind.node.ObjectNode) baseArray.get(i);
          if (shardTc.has("correctness")) {
            baseTc.set("correctness", shardTc.get("correctness").deepCopy());
          }
          if (shardTc.has("output")) {
            baseTc.set("output", shardTc.get("output").deepCopy());
          }
        }
        LOG.info(
            "event=job.parallel.merge.shard_applied rootJobId={} runId={} shardIndex={} range=[{},{})",
            plan.rootJobId, plan.runId, shardIndex, shardStart, shardEnd);
      }

      // Write merged pool and upload to root's output prefix so the root loads it on resume
      Path mergedSnapshot = tempDir.resolve("merged.json");
      objectMapper.writeValue(mergedSnapshot.toFile(), baseArray);
      storageService.uploadToPrefix(plan.rootOutputPrefix, mergedSnapshot, SNAPSHOT_FILE_NAME);
      LOG.info(
          "event=job.parallel.merge.snapshot_uploaded rootJobId={} runId={} totalShards={}",
          plan.rootJobId, plan.runId, plan.totalShards);

    } catch (Exception e) {
      LOG.error(
          "event=job.parallel.merge.failed rootJobId={} runId={} error={}",
          plan.rootJobId, plan.runId, e.getMessage(), e);
    } finally {
      if (tempDir != null) {
        try {
          Files.walk(tempDir)
              .sorted(java.util.Comparator.reverseOrder())
              .forEach(p -> { try { Files.delete(p); } catch (Exception ignored) {} });
        } catch (Exception ignored) {}
      }
    }
  }

  // Writes a plan JSON to GCS when parallelExecuteDryRun=true. Lets you see exactly what
  // would be dispatched (shard count, index ranges, thresholds) without spinning up child VMs.
  private void writeParallelDryRunPlan(
      JobTicket ticket,
      ParallelExecutePlan plan,
      int startIndex,
      int endIndex,
      int totalTests) {
    try {
      List<Map<String, Object>> shardPlans = new ArrayList<>();
      for (int s = 0; s < plan.totalShards; s++) {
        int ss = startIndex + (s * plan.shardSize);
        int se = Math.min(endIndex, ss + plan.shardSize);
        Map<String, Object> shardPlan = new HashMap<>();
        shardPlan.put("shardIndex", s);
        shardPlan.put("rangeStart", ss);
        shardPlan.put("rangeEnd", se);
        shardPlan.put("rangeSize", Math.max(0, se - ss));
        shardPlans.add(shardPlan);
      }
      Map<String, Object> payload = new HashMap<>();
      payload.put("dryRun", true);
      payload.put("runId", plan.runId);
      payload.put("rootJobId", plan.rootJobId);
      payload.put("totalTests", totalTests);
      payload.put("requestedStartIndex", startIndex);
      payload.put("requestedEndIndex", endIndex);
      payload.put("threshold", properties.getParallelExecuteThreshold());
      payload.put("shardSize", plan.shardSize);
      payload.put("totalShards", plan.totalShards);
      payload.put("rootAutoMode", plan.rootAutoMode);
      payload.put("parallelEnabled", properties.isParallelExecuteEnabled());
      payload.put("shardPlan", shardPlans);
      payload.put("createdAt", Instant.now().toString());
      storageService.writeTextToPrefix(
          plan.rootOutputPrefix,
          "parallel/" + plan.runId + "/debug-plan.json",
          objectMapper.writeValueAsString(payload),
          "application/json");
    } catch (Exception e) {
      LOG.warn(
          "event=job.parallel.dry_run.write_failed rootJobId={} error={}",
          plan.rootJobId, e.getMessage());
    }
  }

  private String parallelChildOutputPrefix(String rootOutputPrefix, String runId, String childJobId) {
    String normalized = ensureTrailingSlash(rootOutputPrefix);
    return normalized + "parallel/" + runId + "/children/" + childJobId + "/";
  }

  private MorphyEngineService.StepResult runStrategyByParams(JobTicket ticket, MorphyEngineService engine) {
    String strategy = strParam(ticket, "strategy", "1stOrderComplete");
    validateMutationStrategy(ticket);
    String normalized = strategy.replaceAll("\\s+", "").toLowerCase();
    if ("directedwalk".equals(normalized) || "directed_walk".equals(normalized)) {
      return engine.runDirectedWalk(listParam(ticket, "walkMethods"));
    }
    if ("randomwalk".equals(normalized) || "random_walk".equals(normalized)) {
      return engine.runRandomWalk(
          listParam(ticket, "walkMethods"),
          intParam(ticket, "steps", 1),
          intParam(ticket, "numStartPoints", 1)
      );
    }
    if ("randomtarget".equals(normalized) || "random_target".equals(normalized)) {
      return engine.runRandomTarget(intParam(ticket, "numPairs", 1), strParam(ticket, "midMethodName", "mid"));
    }
    if ("gaoptimizefilter".equals(normalized)) {
      return engine.runGAOptimizeFilter(
          listParam(ticket, "datamorphisms"),
          listParam(ticket, "seedMakers"),
          listParam(ticket, "testSetFilters"),
          strParam(ticket, "testSetMetricsName", "default"),
          intParam(ticket, "steps", 1),
          intParam(ticket, "mutantRatio", 1),
          doubleParam(ticket, "fitnessChangeRate", 0.05)
      );
    }
    if ("gaoptimizeweakestremoval".equals(normalized)) {
      return engine.runGAOptimizeWeakestRemoval(
          listParam(ticket, "datamorphisms"),
          listParam(ticket, "seedMakers"),
          strParam(ticket, "testCaseMetricsName", "default"),
          strParam(ticket, "testSetMetricsName", "default"),
          intParam(ticket, "steps", 1),
          intParam(ticket, "mutantRatio", 1),
          intParam(ticket, "removeRatio", 1),
          doubleParam(ticket, "fitnessChangeRate", 0.05)
      );
    }
    if ("gaoptimizerandomremoval".equals(normalized)) {
      return engine.runGAOptimizeRandomRemoval(
          listParam(ticket, "datamorphisms"),
          listParam(ticket, "seedMakers"),
          strParam(ticket, "testSetMetricsName", "default"),
          intParam(ticket, "steps", 1),
          intParam(ticket, "mutantRatio", 1),
          intParam(ticket, "removeRatio", 1),
          doubleParam(ticket, "fitnessChangeRate", 0.05)
      );
    }
    if ("gaoptimizestrongestmutate".equals(normalized)) {
      return engine.runGAOptimizeStrongestMutation(
          listParam(ticket, "datamorphisms"),
          listParam(ticket, "seedMakers"),
          strParam(ticket, "testCaseMetricsName", "default"),
          strParam(ticket, "testSetMetricsName", "default"),
          intParam(ticket, "steps", 1),
          intParam(ticket, "mutantRatio", 1),
          intParam(ticket, "removeRatio", 1),
          doubleParam(ticket, "fitnessChangeRate", 0.05)
      );
    }
    return engine.translateAndRunStrategy(strategy, ticket.getParams());
  }

  private void runAnalyze(MorphyEngineService engine, JobTicket ticket, Path workspace) throws IOException {
    MorphyTester tester = engine.getTester();
    if (tester == null) {
      throw new IllegalStateException("Morphy tester is not initialized.");
    }

    Map<String, Object> analysis = new HashMap<>();
    analysis.put("testSpecClassName", tester.testSpecClassName);
    analysis.put("inputTypeName", tester.inputTypeName);
    analysis.put("outputTypeName", tester.outputTypeName);
    analysis.put("makeSeeds", tester.seedMakers.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("datamorphisms", tester.datamorphisms.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("metamorphisms", tester.metamorphisms.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("testSetFilters", tester.testSetFilters.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("testSetMetrics", tester.testSetMetrics.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("testCaseMetrics", tester.testCaseMetrics.stream().map(java.lang.reflect.Method::getName).collect(Collectors.toList()));
    analysis.put("testExecuter", tester.testExecuter != null ? tester.testExecuter.getName() : null);

    Path analysisFile = workspace.resolve("outputs").resolve("analysis.json");
    Files.createDirectories(analysisFile.getParent());
    objectMapper.writeValue(analysisFile.toFile(), analysis);
    recordIteration(
        ticket,
        "ANALYZE_SPEC",
        engine,
        new MorphyEngineService.StepResult("ANALYZE_SPEC", safeTestSetSize(engine), safeTestSetSize(engine), "Analysis generated."));
  }

  private String writeWorkerLog(
      JobTicket ticket,
      String workerId,
      WorkerMorphyRequester requester,
      Path logFile,
      JobTicket.JobAction action) throws IOException {

    Files.createDirectories(logFile.getParent());
    try (BufferedWriter writer = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8)) {
      writer.write("jobId=" + ticket.getJobId());
      writer.newLine();
      writer.write("workerId=" + workerId);
      writer.newLine();
      writer.write("phase=" + action);
      writer.newLine();
      writer.write("timestamp=" + Instant.now());
      writer.newLine();
      writer.write("--- Morphy Engine Logs ---");
      writer.newLine();
      requester.appendLogsTo(writer);
    }

    if (ticket.getExecution() != null && ticket.getExecution().getOutputPrefix() != null) {
      return storageService.uploadToPrefix(ticket.getExecution().getOutputPrefix(), logFile, "worker.log");
    }
    return null;
  }

  private boolean isDiagnosticsEnabled(JobTicket ticket) {
    return properties.isDiagnosticsEnabled() || boolParam(ticket, "diagnostics", false);
  }

  private void writeDiagnosticsArtifact(
      JobTicket ticket,
      String workerId,
      Path workspace,
      MorphyEngineService engine,
      JobTicket.JobAction action,
      Throwable failure,
      boolean enabled) {
    if (!enabled || ticket == null || ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return;
    }
    try {
      Path outputDir = workspace == null ? null : workspace.resolve("outputs");
      if (outputDir == null) {
        return;
      }
      Files.createDirectories(outputDir);
      Path diagnosticsFile = outputDir.resolve("worker-diagnostics.json");

      Runtime runtime = Runtime.getRuntime();
      Map<String, Object> payload = new HashMap<>();
      payload.put("generatedAt", Instant.now().toString());
      payload.put("jobId", ticket.getJobId());
      payload.put("workerId", workerId);
      payload.put("phase", action == null ? null : action.name());
      payload.put("failed", failure != null);
      payload.put("failureClass", failure == null ? null : failure.getClass().getName());
      payload.put("failureMessage", failure == null ? null : String.valueOf(failure.getMessage()));
      payload.put("failureStackTrace", failure == null ? null : stackTraceToString(failure));
      payload.put("ticketParams", ticket.getParams() == null ? Map.of() : ticket.getParams());
      payload.put("testSetSize", engine == null ? 0 : safeTestSetSize(engine));
      payload.put(
          "jvmMemory",
          Map.of(
              "maxBytes", runtime.maxMemory(),
              "totalBytes", runtime.totalMemory(),
              "freeBytes", runtime.freeMemory(),
              "usedBytes", runtime.totalMemory() - runtime.freeMemory()));
      payload.put(
          "workerConfig",
          Map.of(
              "subscriptionId", properties.getSubscriptionId(),
              "shardTag", properties.getShardTag(),
              "maxPoolSize", properties.getMaxPoolSize(),
              "warnPoolSize", properties.getWarnPoolSize(),
              "executeChunkSize", properties.getExecuteChunkSize()));
      try {
        var maybeStatus = storageService.readStatus(ticket);
        payload.put("statusSnapshot", maybeStatus.isPresent() ? objectMapper.valueToTree(maybeStatus.get()) : null);
      } catch (Exception ignored) {
        payload.put("statusSnapshot", null);
      }

      objectMapper.writerWithDefaultPrettyPrinter().writeValue(diagnosticsFile.toFile(), payload);
      storageService.uploadToPrefix(ticket.getExecution().getOutputPrefix(), diagnosticsFile, "worker-diagnostics.json");
    } catch (Exception ex) {
      LOG.warn(
          "event=job.process.diagnostics.write_failed jobId={} workerId={} error={}",
          ticket.getJobId(),
          workerId,
          ex.getMessage());
    }
  }

  private String stackTraceToString(Throwable throwable) {
    if (throwable == null) {
      return null;
    }
    StringWriter sw = new StringWriter();
    PrintWriter pw = new PrintWriter(sw);
    throwable.printStackTrace(pw);
    pw.flush();
    return sw.toString();
  }

  private void uploadArtifacts(JobTicket ticket, JobTicket.JobAction action, Path workspace, String logUri) throws IOException {
    if (ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return;
    }

    if (action == JobTicket.JobAction.ANALYZE_SPEC) {
      Path analysisFile = workspace.resolve("outputs").resolve("analysis.json");
      if (Files.exists(analysisFile)) {
        storageService.uploadToPrefix(ticket.getExecution().getOutputPrefix(), analysisFile, "analysis.json");
      }
    }

    Path testSetFile = workspace.resolve(SNAPSHOT_FILE_NAME);
    if (Files.exists(testSetFile)) {
      storageService.uploadToPrefix(ticket.getExecution().getOutputPrefix(), testSetFile, SNAPSHOT_FILE_NAME);
    }
    Path snapshotMeta = workspace.resolve(SNAPSHOT_META_FILE_NAME);
    if (Files.exists(snapshotMeta)) {
      storageService.uploadToPrefix(ticket.getExecution().getOutputPrefix(), snapshotMeta, SNAPSHOT_META_FILE_NAME);
    }
  }

  private List<String> listParam(JobTicket ticket, String key) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return new ArrayList<>();
    }

    Object value = params.get(key);
    if (!(value instanceof List<?> valueList)) {
      return new ArrayList<>();
    }

    List<String> result = new ArrayList<>();
    for (Object item : valueList) {
      result.add(String.valueOf(item));
    }
    return result;
  }

  private String strParam(JobTicket ticket, String key, String defaultValue) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    Object value = params.get(key);
    return value == null ? defaultValue : String.valueOf(value);
  }

  private Map<String, Object> ensureParams(JobTicket ticket) {
    if (ticket.getParams() == null) {
      ticket.setParams(new HashMap<>());
    }
    return ticket.getParams();
  }

  private String rootOutputPrefix(JobTicket ticket) {
    String explicit = strParam(ticket, "controlPrefix", "");
    if (!explicit.isBlank()) {
      return explicit;
    }
    if (ticket == null || ticket.getExecution() == null) {
      return null;
    }
    return ticket.getExecution().getOutputPrefix();
  }

  private String snapshotPrefix(JobTicket ticket) {
    String explicit = strParam(ticket, "snapshotPrefix", "");
    if (!explicit.isBlank()) {
      return explicit;
    }
    return rootOutputPrefix(ticket);
  }

  private String ensureTrailingSlash(String prefix) {
    if (prefix == null || prefix.isBlank()) {
      return prefix;
    }
    return prefix.endsWith("/") ? prefix : prefix + "/";
  }

  private String toGcsUri(String prefix, String relativeName) {
    String base = ensureTrailingSlash(prefix);
    return base == null ? null : base + relativeName;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> mapValue(Object value) {
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> result = new HashMap<>();
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        result.put(String.valueOf(entry.getKey()), entry.getValue());
      }
      return result;
    }
    return Map.of();
  }

  private int intParam(JobTicket ticket, String key, int defaultValue) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(String.valueOf(params.get(key)));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private double doubleParam(JobTicket ticket, String key, double defaultValue) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    try {
      return Double.parseDouble(String.valueOf(params.get(key)));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private int clampToRange(int value, int min, int max) {
    if (value < min) {
      return min;
    }
    if (value > max) {
      return max;
    }
    return value;
  }

  private int toInt(Object value) {
    if (value == null) {
      return 0;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(value));
    } catch (NumberFormatException ignored) {
      return 0;
    }
  }

  private Map<String, Object> mergeMaps(Map<String, Object> base, Map<String, Object> extra) {
    Map<String, Object> result = new HashMap<>();
    if (base != null) {
      result.putAll(base);
    }
    if (extra != null) {
      result.putAll(extra);
    }
    return result;
  }

  private Map<String, Integer> collectCorrectnessCounts(MorphyEngineService engine) {
    MorphyTester tester = engine == null ? null : engine.getTester();
    int total = tester == null || tester.testSet == null ? 0 : tester.testSet.size();
    int pass = 0;
    int fail = 0;
    int pending = 0;
    if (tester != null && tester.testSet != null) {
      for (morphy.annotations.TestCase<Object, Object> tc : tester.testSet) {
        String correctness = tc == null ? "" : String.valueOf(tc.correctness == null ? "" : tc.correctness).trim();
        if (correctness.isBlank()) {
          pending++;
          continue;
        }
        boolean hasPass = false;
        boolean hasFail = false;
        String[] tokens = correctness.split(";");
        for (String token : tokens) {
          String part = token == null ? "" : token.trim();
          if (part.isBlank()) {
            continue;
          }
          String value = part;
          int equalsAt = part.indexOf('=');
          if (equalsAt >= 0 && equalsAt < part.length() - 1) {
            value = part.substring(equalsAt + 1).trim();
          }
          String normalized = value.toLowerCase();
          if ("fail".equals(normalized) || "failed".equals(normalized) || "error".equals(normalized)) {
            hasFail = true;
          } else if ("pass".equals(normalized) || "passed".equals(normalized) || "success".equals(normalized)) {
            hasPass = true;
          }
        }
        if (hasFail) {
          fail++;
        } else if (hasPass) {
          pass++;
        } else {
          pending++;
        }
      }
    }
    Map<String, Integer> counts = new HashMap<>();
    counts.put("correctnessPassCount", pass);
    counts.put("correctnessFailCount", fail);
    counts.put("correctnessPendingCount", pending);
    counts.put("correctnessTotalCount", total);
    return counts;
  }

  private void persistCheckpoint(
      JobTicket ticket,
      MorphyEngineService engine,
      Path localTempMts,
      String phase,
      Map<String, Object> params) {
    try {
      if (localTempMts == null) {
        return;
      }
      engine.saveSnapshot(localTempMts);
      Path metadataPath = localTempMts.resolveSibling(SNAPSHOT_META_FILE_NAME);
      Map<String, Object> metadata = new HashMap<>();
      metadata.put("version", "1.0");
      metadata.put("savedAt", Instant.now().toString());
      metadata.put("phase", phase);
      metadata.put("jobId", ticket == null ? null : ticket.getJobId());
      metadata.put("params", params == null ? Map.of() : params);
      metadata.put("testCaseCount", safeTestSetSize(engine));
      metadata.put(
          "rngState",
          Map.of(
              "supported", false,
              "reason", "MorphyTester does not expose deterministic RNG snapshot state."));
      objectMapper.writerWithDefaultPrettyPrinter().writeValue(metadataPath.toFile(), metadata);
    } catch (IOException e) {
      throw new RuntimeException("Failed to persist checkpoint.", e);
    }
  }

  private void recordIteration(JobTicket ticket, String phase, MorphyEngineService.StepResult step) {
    recordIteration(ticket, phase, null, step);
  }

  private void recordIteration(JobTicket ticket, String phase, MorphyEngineService engine, MorphyEngineService.StepResult step) {
    String summary = step == null ? "No action taken." : step.summary();
    List<String> producedIds = step == null || step.producedIds() == null ? List.of() : step.producedIds();
    List<String> failures = step == null || step.failures() == null ? List.of() : step.failures();
    List<String> nextActions = computeNextActions(engine, step == null ? List.<String>of() : step.producedIds());
    Map<String, Object> details = new HashMap<>();
    if (step != null) {
      details.put("beforeCount", step.beforeCount());
      details.put("afterCount", step.afterCount());
      if (step.details() != null) {
        details.putAll(step.details());
      }
    }
    details.put("phase", phase);
    try {
      statusService.appendIteration(ticket, phase, JobStatus.ProcessStatus.SUCCESS, summary, summary, producedIds, failures, nextActions, details);
    } catch (IOException e) {
      LOG.warn("event=job.process.record_iteration_failed jobId={} phase={} error={}", ticket.getJobId(), phase, e.getMessage());
    }
  }

  private void appendSkippedIteration(JobTicket ticket, String phase, String message) {
    appendSkippedIteration(ticket, phase, null, message);
  }

  private void appendSkippedIteration(JobTicket ticket, String phase, MorphyEngineService engine, String message) {
    List<String> nextActions = computeNextActions(engine, List.of());
    try {
      statusService.appendIteration(
          ticket,
          phase,
          JobStatus.ProcessStatus.SKIPPED,
          message,
          message,
          List.of(),
          List.of(),
          nextActions,
          Map.of("skipped", true, "phase", phase));
    } catch (IOException e) {
      LOG.warn("event=job.process.record_iteration_failed jobId={} phase={} error={}", ticket.getJobId(), phase, e.getMessage());
    }
  }

  private List<String> computeNextActions(MorphyEngineService engine, List<String> producedIds) {
    MorphyTester tester = engine == null ? null : engine.getTester();
    if (tester == null) {
      return List.of(JobTicket.JobAction.ANALYZE_SPEC.name());
    }

    LinkedHashSet<String> actions = new LinkedHashSet<>();
    actions.add("ANALYZE_SPEC");
    if (tester.seedMakers != null && !tester.seedMakers.isEmpty()) {
      actions.add("MAKE_SEEDS");
    }
    if (tester.datamorphisms != null && !tester.datamorphisms.isEmpty()) {
      actions.add("MUTATE");
      actions.add("DIRECTED_WALK");
      actions.add("RANDOM_WALK");
      actions.add("RANDOM_TARGET");
      if (tester.seedMakers != null && !tester.seedMakers.isEmpty()) {
        actions.add("GA_OPTIMIZE_FILTER");
        actions.add("GA_OPTIMIZE_WEAKEST_REMOVAL");
        actions.add("GA_OPTIMIZE_RANDOM_REMOVAL");
        actions.add("GA_OPTIMIZE_STRONGEST_MUTATE");
      }
    }
    if (tester.testSetFilters != null && !tester.testSetFilters.isEmpty()) {
      actions.add("FILTER");
    }
    if (tester.testExecuter != null) {
      actions.add("EXECUTE");
    }
    if (tester.metamorphisms != null && !tester.metamorphisms.isEmpty()) {
      actions.add("CHECK_METAMORPHISMS");
    }
    if (tester.testSetMetrics != null && !tester.testSetMetrics.isEmpty()) {
      actions.add("MEASURE");
    }
    actions.add("SAVE_STATE");
    actions.add("LOAD_STATE");
    if (producedIds != null && !producedIds.isEmpty() && tester.testExecuter != null) {
      actions.add("MEASURE");
    }
    return new ArrayList<>(actions);
  }

  private int safeTestSetSize(MorphyEngineService engine) {
    MorphyTester tester = engine.getTester();
    return tester == null || tester.testSet == null ? 0 : tester.testSet.size();
  }

  private boolean enforcePoolLimitForPhase(JobTicket ticket, MorphyEngineService engine, String phase) {
    int size = safeTestSetSize(engine);
    int warnLimit = properties.getWarnPoolSize();
    int maxLimit = properties.getMaxPoolSize();
    if (warnLimit > 0 && size > warnLimit) {
      LOG.warn(
          "event=job.pool_size.warning jobId={} phase={} size={} warnLimit={} maxLimit={}",
          ticket == null ? null : ticket.getJobId(),
          phase,
          size,
          warnLimit,
          maxLimit);
    }
    if (maxLimit > 0 && size > maxLimit) {
      appendSkippedIteration(
          ticket,
          phase,
          engine,
          "Pool size limit exceeded for "
              + phase
              + ": size="
              + size
              + ", limit="
              + maxLimit
              + ". Use chunked execution (startIndex/endIndex) for large pools.");
      return false;
    }
    return true;
  }

  private String normalizeStrategyName(String strategy) {
    return strategy == null ? "" : strategy.replaceAll("[\\s_-]", "").toLowerCase();
  }

  private String normalizeActionName(String actionName) {
    return actionName == null ? "" : actionName.replaceAll("[\\s_-]", "").toUpperCase();
  }

  private boolean boolParam(JobTicket ticket, String key, boolean defaultValue) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    Object value = params.get(key);
    if (value instanceof Boolean boolValue) {
      return boolValue;
    }
    String normalized = String.valueOf(value).trim().toLowerCase();
    if ("true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized)) {
      return true;
    }
    if ("false".equals(normalized) || "0".equals(normalized) || "no".equals(normalized)) {
      return false;
    }
    return defaultValue;
  }

  private void ensureNotCancelled(JobTicket ticket) {
    String controlPrefix = rootOutputPrefix(ticket);
    if (controlPrefix == null || controlPrefix.isBlank()) {
      return;
    }
    if (storageService.existsInPrefix(controlPrefix, CANCEL_MARKER_FILE_NAME)) {
      throw new JobPausedException("Job paused/cancelled by user request.");
    }
  }

  private void enforceRequiredMetamorphisms(MorphyEngineService engine) {
    MorphyTester tester = engine == null ? null : engine.getTester();
    if (tester == null || tester.metamorphisms == null || tester.metamorphisms.isEmpty()) {
      throw new IllegalArgumentException("Spec load failed: no @Metamorphism methods found.");
    }
  }

  private JobTicket.JobAction resolveSingleStepTarget(JobTicket ticket, List<JobTicket.JobAction> recipe) {
    String explicit = normalizeActionName(strParam(ticket, "stepAction", ""));
    if (!explicit.isBlank()) {
      for (JobTicket.JobAction candidate : recipe) {
        if (normalizeActionName(candidate.name()).equals(explicit)) {
          return candidate;
        }
      }
      throw new IllegalArgumentException("Unsupported stepAction for recipe: " + explicit);
    }
    String requestedStart = normalizeActionName(strParam(ticket, "recipeStartPhase", ""));
    if (!requestedStart.isBlank()) {
      for (JobTicket.JobAction candidate : recipe) {
        if (normalizeActionName(candidate.name()).equals(requestedStart)) {
          return candidate;
        }
      }
      throw new IllegalArgumentException("Invalid recipeStartPhase for STEP queue mode: " + requestedStart);
    }
    Set<String> completed = completedRecipePhases(ticket);
    for (JobTicket.JobAction candidate : recipe) {
      if (!completed.contains(normalizeActionName(candidate.name()))) {
        return candidate;
      }
    }
    return null;
  }

  private boolean hasRemainingRecipeSteps(JobTicket ticket, List<JobTicket.JobAction> recipe, JobTicket.JobAction executed) {
    Set<String> completed = completedRecipePhases(ticket);
    if (executed != null) {
      completed.add(normalizeActionName(executed.name()));
    }
    for (JobTicket.JobAction candidate : recipe) {
      if (!completed.contains(normalizeActionName(candidate.name()))) {
        return true;
      }
    }
    return false;
  }

  private Set<String> completedRecipePhases(JobTicket ticket) {
    Set<String> completed = new LinkedHashSet<>();
    try {
      var maybeStatus = storageService.readStatus(ticket);
      if (maybeStatus.isEmpty() || maybeStatus.get().getIterations() == null) {
        return completed;
      }
      for (JobStatus.Iteration iteration : maybeStatus.get().getIterations()) {
        if (iteration == null || iteration.getStatus() != JobStatus.ProcessStatus.SUCCESS) {
          continue;
        }
        String phase = null;
        if (iteration.getDetails() != null && iteration.getDetails().get("phase") != null) {
          phase = String.valueOf(iteration.getDetails().get("phase"));
        } else {
          phase = iteration.getSummary();
        }
        if (phase != null) {
          completed.add(normalizeActionName(phase));
        }
      }
    } catch (Exception ignored) {
      // best effort; fallback to no completed steps
    }
    return completed;
  }

  private long resolveStepTimeoutMs(JobTicket ticket, String phase) {
    long defaultTimeout = properties.getDefaultStepTimeoutMs();
    long fromTicket = longParam(ticket, "stepTimeoutMs", defaultTimeout);
    return fromTicket <= 0 ? defaultTimeout : fromTicket;
  }

  private void enforceStepTimeout(JobTicket ticket, String phase, long startedAtMillis) {
    long timeoutMs = resolveStepTimeoutMs(ticket, phase);
    if (timeoutMs <= 0) {
      return;
    }
    long elapsed = System.currentTimeMillis() - startedAtMillis;
    if (elapsed > timeoutMs) {
      throw new RuntimeException(
          "Step timeout exceeded for " + phase + ": elapsedMs=" + elapsed + ", timeoutMs=" + timeoutMs);
    }
  }

  private String idempotencyMarkerName(JobTicket ticket, String phase, Map<String, Object> stepParams) {
    String explicitStepKey = "";
    if (ticket != null && ticket.getParams() != null) {
      Object value = ticket.getParams().get("stepIdempotencyKeys");
      if (value instanceof Map<?, ?> mapValue) {
        Object keyValue = mapValue.get(phase);
        if (keyValue != null) {
          explicitStepKey = String.valueOf(keyValue);
        }
      }
    }
    String globalKey = strParam(ticket, "idempotencyKey", "");
    String payloadHash = hashStable(Map.of(
        "phase", phase,
        "jobId", ticket == null ? null : ticket.getJobId(),
        "params", stepParams == null ? Map.of() : stepParams));
    String markerKey = !explicitStepKey.isBlank() ? explicitStepKey : (!globalKey.isBlank() ? globalKey + ":" + phase : payloadHash);
    return "idempotency/" + hashStable(markerKey) + ".done.json";
  }

  private boolean isStepAlreadyProcessed(JobTicket ticket, String phase, Map<String, Object> stepParams) {
    if (ticket == null || ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return false;
    }
    return storageService.existsInPrefix(
        ticket.getExecution().getOutputPrefix(),
        idempotencyMarkerName(ticket, phase, stepParams));
  }

  private void markStepProcessed(JobTicket ticket, String phase, Map<String, Object> stepParams, String summary) {
    if (ticket == null || ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return;
    }
    try {
      String marker = idempotencyMarkerName(ticket, phase, stepParams);
      Map<String, Object> payload = new HashMap<>();
      payload.put("version", "1.0");
      payload.put("phase", phase);
      payload.put("summary", summary);
      payload.put("jobId", ticket.getJobId());
      payload.put("savedAt", Instant.now().toString());
      payload.put("params", stepParams == null ? Map.of() : stepParams);
      storageService.writeTextToPrefix(
          ticket.getExecution().getOutputPrefix(),
          marker,
          objectMapper.writeValueAsString(payload),
          "application/json");
    } catch (Exception e) {
      LOG.warn(
          "event=job.process.idempotency_marker_write_failed jobId={} phase={} error={}",
          ticket.getJobId(),
          phase,
          e.getMessage());
    }
  }

  private String hashStable(Object payload) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      String text = payload instanceof String ? (String) payload : objectMapper.writeValueAsString(payload);
      byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(bytes);
    } catch (Exception e) {
      return String.valueOf(payload == null ? "" : payload.hashCode());
    }
  }

  private long longParam(JobTicket ticket, String key, long defaultValue) {
    Map<String, Object> params = ticket.getParams();
    if (params == null || !params.containsKey(key)) {
      return defaultValue;
    }
    try {
      return Long.parseLong(String.valueOf(params.get(key)));
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  private void clearCancelMarker(JobTicket ticket) {
    String controlPrefix = rootOutputPrefix(ticket);
    if (controlPrefix == null || controlPrefix.isBlank()) {
      return;
    }
    storageService.deleteFromPrefix(controlPrefix, CANCEL_MARKER_FILE_NAME);
  }

  private boolean shouldClearCancelMarkerOnFinish(JobTicket ticket) {
    return !boolParam(ticket, "parallelExecuteChild", false);
  }

  private boolean isParallelDispatchPause(JobPausedException exception) {
    if (exception == null || exception.getMessage() == null) {
      return false;
    }
    return exception.getMessage().contains("Parallel EXECUTE shards dispatched");
  }

  private void safeMarkFailed(JobTicket ticket, String workerId, String error) {
    try {
      statusService.markFailed(ticket, workerId, error);
    } catch (Throwable markError) {
      LOG.error(
          "event=job.process.mark_failed_error jobId={} workerId={} originalError={} markError={}",
          ticket == null ? null : ticket.getJobId(),
          workerId,
          error,
          markError.toString(),
          markError);
    }
  }
}
