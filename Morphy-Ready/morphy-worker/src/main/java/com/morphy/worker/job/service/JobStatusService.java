package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morphy.worker.job.config.WorkerProperties;
import com.morphy.worker.job.model.JobStatus;
import com.morphy.worker.job.model.JobTicket;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class JobStatusService {
  private final JobStorageService storageService;
  private final WorkerProperties properties;
  private final ObjectMapper objectMapper;

  public JobStatusService(
      JobStorageService storageService,
      WorkerProperties properties,
      ObjectMapper objectMapper) {
    this.storageService = storageService;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public void markRunning(JobTicket ticket, String workerId) throws IOException {
    JobStatus status = storageService.readStatus(ticket).orElseGet(() -> base(ticket.getJobId(), JobStatus.State.QUEUED));
    Instant now = Instant.now();
    status.setState(JobStatus.State.RUNNING);
    status.setPhase("RUNNING");
    status.setStatusVersion(nextVersion(status));

    JobStatus.Worker worker = status.getWorker();
    if (worker == null) {
      worker = new JobStatus.Worker();
      status.setWorker(worker);
    }
    worker.setWorkerId(workerId);
    if (status.getTimestamps() == null) {
      status.setTimestamps(new JobStatus.Timestamps());
    }
    if (status.getTimestamps().getQueuedAt() == null) {
      status.getTimestamps().setQueuedAt(now);
    }
    status.getTimestamps().setStartedAt(now);
    status.getTimestamps().setUpdatedAt(now);

    if (status.getProgress() == null) {
      status.setProgress(new JobStatus.Progress());
    }
    status.getProgress().setPercent(0);
    status.getProgress().setCompletedIterations(0);
    if (status.getProgress().getTotalIterations() == null) {
      status.getProgress().setTotalIterations(0);
    }
    storageService.writeStatus(ticket, status);
  }

  public void markDone(JobTicket ticket, String workerId, String logUri) throws IOException {
    JobStatus status = storageService.readStatus(ticket).orElseGet(() -> base(ticket.getJobId(), JobStatus.State.RUNNING));
    Instant now = Instant.now();
    status.setState(JobStatus.State.COMPLETED);
    status.setPhase("COMPLETED");
    status.setStatusVersion(nextVersion(status));
    status.setErrorSummary(null);
    if (status.getWorker() == null) {
      status.setWorker(new JobStatus.Worker());
    }
    status.getWorker().setWorkerId(workerId);
    if (status.getProgress() == null) {
      status.setProgress(new JobStatus.Progress());
    }
    status.getProgress().setPercent(100);
    if (status.getTimestamps() == null) {
      status.setTimestamps(new JobStatus.Timestamps());
    }
    status.getTimestamps().setUpdatedAt(now);
    status.getTimestamps().setFinishedAt(now);

    JobStatus.LogSummary summary = status.getLogSummary();
    if (summary == null) {
      summary = new JobStatus.LogSummary();
      status.setLogSummary(summary);
    }
    summary.setLastMessage("Completed.");
    summary.setTail(new ArrayList<>());
    summary.setLineCount(1);
    if (logUri != null) {
      summary.setTail(java.util.List.of(logUri));
    }

    storageService.writeStatus(ticket, status);
  }

  public void markPaused(JobTicket ticket, String workerId, String reason) throws IOException {
    JobStatus status = storageService.readStatus(ticket).orElseGet(() -> base(ticket.getJobId(), JobStatus.State.RUNNING));
    Instant now = Instant.now();
    status.setState(JobStatus.State.PAUSED);
    status.setPhase("PAUSED");
    status.setStatusVersion(nextVersion(status));
    status.setErrorSummary(reason);
    if (status.getWorker() == null) {
      status.setWorker(new JobStatus.Worker());
    }
    status.getWorker().setWorkerId(workerId);
    if (status.getTimestamps() == null) {
      status.setTimestamps(new JobStatus.Timestamps());
    }
    status.getTimestamps().setUpdatedAt(now);
    status.getTimestamps().setFinishedAt(now);

    if (status.getLogSummary() == null) {
      status.setLogSummary(new JobStatus.LogSummary());
    }
    status.getLogSummary().setLastMessage(reason == null ? "Paused." : reason);

    storageService.writeStatus(ticket, status);
  }

  public void markFailed(JobTicket ticket, String workerId, String error) throws IOException {
    JobStatus status = storageService.readStatus(ticket).orElseGet(() -> base(ticket.getJobId(), JobStatus.State.RUNNING));
    Instant now = Instant.now();
    status.setState(JobStatus.State.FAILED);
    status.setPhase("FAILED");
    status.setStatusVersion(nextVersion(status));
    status.setErrorSummary(error);
    if (status.getWorker() == null) {
      status.setWorker(new JobStatus.Worker());
    }
    status.getWorker().setWorkerId(workerId);
    if (status.getTimestamps() == null) {
      status.setTimestamps(new JobStatus.Timestamps());
    }
    status.getTimestamps().setUpdatedAt(now);
    status.getTimestamps().setFinishedAt(now);

    storageService.writeStatus(ticket, status);
  }

  public void appendIteration(
      JobTicket ticket,
      String phase,
      JobStatus.ProcessStatus processStatus,
      String summary,
      String message,
      List<String> producedIds,
      List<String> failures,
      List<String> nextActions,
      java.util.Map<String, Object> details)
      throws IOException {
    JobStatus status = storageService.readStatus(ticket).orElseGet(() -> base(ticket.getJobId(), JobStatus.State.RUNNING));
    Instant now = Instant.now();
    if (status.getProgress() == null) {
      status.setProgress(new JobStatus.Progress());
    }
    if (status.getTimestamps() == null) {
      status.setTimestamps(new JobStatus.Timestamps());
      status.getTimestamps().setQueuedAt(now);
    }
    List<JobStatus.Iteration> iterations = status.getIterations();
    if (iterations == null) {
      iterations = new ArrayList<>();
      status.setIterations(iterations);
    }
    int totalSeen = status.getProgress().getTotalIterationsSeen() == null ? 0 : status.getProgress().getTotalIterationsSeen();
    int nextIndex = totalSeen + 1;
    JobStatus.Iteration fullIteration =
        createIteration(nextIndex, processStatus, now, summary, producedIds, failures, nextActions, details);
    persistFullIterationArtifact(ticket, phase, fullIteration);
    JobStatus.Iteration iteration = compactIteration(fullIteration);
    if (nextActions != null && !nextActions.isEmpty()) {
      iteration.setNextActions(nextActions);
      status.setNextActions(nextActions);
    } else {
      status.setNextActions(null);
    }
    status.setPhase(phase);

    int completed = status.getProgress().getCompletedIterations() == null ? 0 : status.getProgress().getCompletedIterations();
    int total = status.getProgress().getTotalIterations() == null ? 0 : status.getProgress().getTotalIterations();
    status.getProgress().setTotalIterationsSeen(nextIndex);
    if (processStatus == JobStatus.ProcessStatus.SUCCESS) {
      status.getProgress().setCompletedIterations(completed + 1);
      if (status.getProgress().getPercent() == null || total == 0) {
        status.getProgress().setPercent(0);
      }
    }
    if (status.getLogSummary() == null) {
      status.setLogSummary(new JobStatus.LogSummary());
    }
    status.getLogSummary().setLastMessage(message == null ? phase : message);
    status.getLogSummary().setLineCount(status.getLogSummary().getLineCount() == null ? 0 : status.getLogSummary().getLineCount() + 1);
    status.setStatusVersion(nextVersion(status));
    status.getTimestamps().setUpdatedAt(now);
    iterations.add(iteration);
    trimIterations(status, iterations);
    storageService.writeStatus(ticket, status);
  }

  public void appendIteration(
      JobTicket ticket,
      String phase,
      JobStatus.ProcessStatus processStatus,
      String summary,
      String message) throws IOException {
    appendIteration(ticket, phase, processStatus, summary, message, null, null, null, null);
  }

  private JobStatus base(String jobId, JobStatus.State state) {
    JobStatus status = new JobStatus();
    status.setVersion("1.0");
    status.setJobId(jobId);
    status.setState(state);
    status.setPhase(state.name());
    status.setStatusVersion(1L);

    JobStatus.Progress progress = new JobStatus.Progress();
    progress.setCompletedIterations(0);
    progress.setTotalIterations(0);
    progress.setPercent(0);
    progress.setTotalIterationsSeen(0);
    progress.setTruncatedIterations(0);
    status.setProgress(progress);

    JobStatus.LogSummary logSummary = new JobStatus.LogSummary();
    logSummary.setLastMessage("Initialized");
    logSummary.setLineCount(0);
    logSummary.setTail(new ArrayList<>());
    status.setLogSummary(logSummary);

    JobStatus.Timestamps timestamps = new JobStatus.Timestamps();
    timestamps.setQueuedAt(Instant.now());
    timestamps.setUpdatedAt(Instant.now());
    status.setTimestamps(timestamps);
    return status;
  }

  private long nextVersion(JobStatus status) {
    return status.getStatusVersion() == null ? 1L : status.getStatusVersion() + 1L;
  }

  private JobStatus.Iteration createIteration(
      int index,
      JobStatus.ProcessStatus processStatus,
      Instant now,
      String summary,
      List<String> producedIds,
      List<String> failures,
      List<String> nextActions,
      Map<String, Object> details) {
    JobStatus.Iteration iteration = new JobStatus.Iteration();
    iteration.setIndex(index);
    iteration.setStatus(processStatus);
    iteration.setStartedAt(now);
    iteration.setEndedAt(now);
    iteration.setSummary(summary);
    if (producedIds != null && !producedIds.isEmpty()) {
      iteration.setProducedIds(new ArrayList<>(producedIds));
    }
    if (failures != null && !failures.isEmpty()) {
      iteration.setFailures(new ArrayList<>(failures));
    }
    if (nextActions != null && !nextActions.isEmpty()) {
      iteration.setNextActions(new ArrayList<>(nextActions));
    }
    if (details != null && !details.isEmpty()) {
      iteration.setDetails(details);
    }
    return iteration;
  }

  private JobStatus.Iteration compactIteration(JobStatus.Iteration fullIteration) {
    JobStatus.Iteration compact = new JobStatus.Iteration();
    compact.setIndex(fullIteration.getIndex());
    compact.setStatus(fullIteration.getStatus());
    compact.setStartedAt(fullIteration.getStartedAt());
    compact.setEndedAt(fullIteration.getEndedAt());
    compact.setSummary(fullIteration.getSummary());
    compact.setNextActions(fullIteration.getNextActions());
    if (fullIteration.getDetails() != null && !fullIteration.getDetails().isEmpty()) {
      compact.setDetails(fullIteration.getDetails());
    }
    if (fullIteration.getProducedIds() != null && !fullIteration.getProducedIds().isEmpty()) {
      int maxProduced = Math.max(0, properties.getStatusMaxProducedIds());
      List<String> produced = fullIteration.getProducedIds();
      if (maxProduced > 0 && produced.size() > maxProduced) {
        compact.setProducedIds(new ArrayList<>(produced.subList(0, maxProduced)));
        var details = compact.getDetails() == null ? new java.util.HashMap<String, Object>() : new java.util.HashMap<>(compact.getDetails());
        details.put("producedIdsTruncated", true);
        details.put("producedIdsTotal", produced.size());
        compact.setDetails(details);
      } else {
        compact.setProducedIds(new ArrayList<>(produced));
      }
    }
    if (fullIteration.getFailures() != null && !fullIteration.getFailures().isEmpty()) {
      int maxFailures = Math.max(0, properties.getStatusMaxFailures());
      List<String> failures = fullIteration.getFailures();
      if (maxFailures > 0 && failures.size() > maxFailures) {
        compact.setFailures(new ArrayList<>(failures.subList(0, maxFailures)));
        var details = compact.getDetails() == null ? new java.util.HashMap<String, Object>() : new java.util.HashMap<>(compact.getDetails());
        details.put("failuresTruncated", true);
        details.put("failuresTotal", failures.size());
        compact.setDetails(details);
      } else {
        compact.setFailures(new ArrayList<>(failures));
      }
    }
    return compact;
  }

  private void trimIterations(JobStatus status, List<JobStatus.Iteration> iterations) {
    int maxIterations = Math.max(0, properties.getStatusMaxIterations());
    if (maxIterations <= 0 || iterations == null || iterations.size() <= maxIterations) {
      return;
    }
    int removeCount = iterations.size() - maxIterations;
    iterations.subList(0, removeCount).clear();
    if (status.getProgress() == null) {
      status.setProgress(new JobStatus.Progress());
    }
    int truncated = status.getProgress().getTruncatedIterations() == null ? 0 : status.getProgress().getTruncatedIterations();
    status.getProgress().setTruncatedIterations(truncated + removeCount);
  }

  private void persistFullIterationArtifact(JobTicket ticket, String phase, JobStatus.Iteration iteration) {
    if (!properties.isStatusPersistFullIterations()) {
      return;
    }
    if (ticket == null || ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return;
    }
    try {
      String relativeName = String.format("events/iter-%06d.json", iteration.getIndex() == null ? 0 : iteration.getIndex());
      Map<String, Object> payload = new HashMap<>();
      payload.put("index", iteration.getIndex());
      payload.put("phase", phase);
      payload.put("status", iteration.getStatus() == null ? null : iteration.getStatus().name());
      payload.put("startedAt", iteration.getStartedAt() == null ? null : iteration.getStartedAt().toString());
      payload.put("endedAt", iteration.getEndedAt() == null ? null : iteration.getEndedAt().toString());
      payload.put("summary", iteration.getSummary());
      payload.put("producedIds", iteration.getProducedIds() == null ? List.of() : iteration.getProducedIds());
      payload.put("failures", iteration.getFailures() == null ? List.of() : iteration.getFailures());
      payload.put("nextActions", iteration.getNextActions() == null ? List.of() : iteration.getNextActions());
      payload.put("details", iteration.getDetails() == null ? Map.of() : iteration.getDetails());
      storageService.writeTextToPrefix(
          ticket.getExecution().getOutputPrefix(),
          relativeName,
          objectMapper.writeValueAsString(payload),
          "application/json");
    } catch (Exception ignored) {
      // best effort; status write should still proceed
    }
  }
}
