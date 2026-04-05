package com.morphy.worker.job.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class JobStatus {
  private String version;
  private String jobId;
  private State state;
  private String phase;
  private Long statusVersion;
  private Worker worker;
  private ResolvedPlan resolvedPlan;
  private List<String> nextActions;
  private Progress progress;
  private List<Iteration> iterations;
  private LogSummary logSummary;
  private String errorSummary;
  private Timestamps timestamps;

  public String getVersion() {
    return version;
  }

  public void setVersion(String version) {
    this.version = version;
  }

  public String getJobId() {
    return jobId;
  }

  public void setJobId(String jobId) {
    this.jobId = jobId;
  }

  public State getState() {
    return state;
  }

  public void setState(State state) {
    this.state = state;
  }

  public String getPhase() {
    return phase;
  }

  public void setPhase(String phase) {
    this.phase = phase;
  }

  public Long getStatusVersion() {
    return statusVersion;
  }

  public void setStatusVersion(Long statusVersion) {
    this.statusVersion = statusVersion;
  }

  public Worker getWorker() {
    return worker;
  }

  public void setWorker(Worker worker) {
    this.worker = worker;
  }

  public ResolvedPlan getResolvedPlan() {
    return resolvedPlan;
  }

  public void setResolvedPlan(ResolvedPlan resolvedPlan) {
    this.resolvedPlan = resolvedPlan;
  }

  public List<String> getNextActions() {
    return nextActions;
  }

  public void setNextActions(List<String> nextActions) {
    this.nextActions = nextActions;
  }

  public Progress getProgress() {
    return progress;
  }

  public void setProgress(Progress progress) {
    this.progress = progress;
  }

  public List<Iteration> getIterations() {
    return iterations;
  }

  public void setIterations(List<Iteration> iterations) {
    this.iterations = iterations;
  }

  public LogSummary getLogSummary() {
    return logSummary;
  }

  public void setLogSummary(LogSummary logSummary) {
    this.logSummary = logSummary;
  }

  public String getErrorSummary() {
    return errorSummary;
  }

  public void setErrorSummary(String errorSummary) {
    this.errorSummary = errorSummary;
  }

  public Timestamps getTimestamps() {
    return timestamps;
  }

  public void setTimestamps(Timestamps timestamps) {
    this.timestamps = timestamps;
  }

  public enum State {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    DONE,
    FAILED
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Worker {
    private String workerId;
    private String lockUri;

    public String getWorkerId() {
      return workerId;
    }

    public void setWorkerId(String workerId) {
      this.workerId = workerId;
    }

    public String getLockUri() {
      return lockUri;
    }

    public void setLockUri(String lockUri) {
      this.lockUri = lockUri;
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class ResolvedPlan {
    private String specClassName;
    private String commandPreset;
    private Integer totalIterations;

    public String getSpecClassName() {
      return specClassName;
    }

    public void setSpecClassName(String specClassName) {
      this.specClassName = specClassName;
    }

    public String getCommandPreset() {
      return commandPreset;
    }

    public void setCommandPreset(String commandPreset) {
      this.commandPreset = commandPreset;
    }

    public Integer getTotalIterations() {
      return totalIterations;
    }

    public void setTotalIterations(Integer totalIterations) {
      this.totalIterations = totalIterations;
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Progress {
    private Integer completedIterations;
    private Integer totalIterations;
    private Integer percent;
    private Integer totalIterationsSeen;
    private Integer truncatedIterations;

    public Integer getCompletedIterations() {
      return completedIterations;
    }

    public void setCompletedIterations(Integer completedIterations) {
      this.completedIterations = completedIterations;
    }

    public Integer getTotalIterations() {
      return totalIterations;
    }

    public void setTotalIterations(Integer totalIterations) {
      this.totalIterations = totalIterations;
    }

    public Integer getPercent() {
      return percent;
    }

    public void setPercent(Integer percent) {
      this.percent = percent;
    }

    public Integer getTotalIterationsSeen() {
      return totalIterationsSeen;
    }

    public void setTotalIterationsSeen(Integer totalIterationsSeen) {
      this.totalIterationsSeen = totalIterationsSeen;
    }

    public Integer getTruncatedIterations() {
      return truncatedIterations;
    }

    public void setTruncatedIterations(Integer truncatedIterations) {
      this.truncatedIterations = truncatedIterations;
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Iteration {
    private Integer index;
    private ProcessStatus status;
    private Instant startedAt;
    private Instant endedAt;
  private String summary;
    private List<Artifact> artifacts;
    private List<String> producedIds;
    private List<String> failures;
    private List<String> nextActions;
    private Map<String, Object> details;

    public Integer getIndex() {
      return index;
    }

    public void setIndex(Integer index) {
      this.index = index;
    }

    public ProcessStatus getStatus() {
      return status;
    }

    public void setStatus(ProcessStatus status) {
      this.status = status;
    }

    public Instant getStartedAt() {
      return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
      this.startedAt = startedAt;
    }

    public Instant getEndedAt() {
      return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
      this.endedAt = endedAt;
    }

    public String getSummary() {
      return summary;
    }

    public void setSummary(String summary) {
      this.summary = summary;
    }

    public List<Artifact> getArtifacts() {
      return artifacts;
    }

    public void setArtifacts(List<Artifact> artifacts) {
      this.artifacts = artifacts;
    }

    public List<String> getProducedIds() {
      return producedIds;
    }

    public void setProducedIds(List<String> producedIds) {
      this.producedIds = producedIds;
    }

    public List<String> getFailures() {
      return failures;
    }

    public void setFailures(List<String> failures) {
      this.failures = failures;
    }

    public List<String> getNextActions() {
      return nextActions;
    }

    public void setNextActions(List<String> nextActions) {
      this.nextActions = nextActions;
    }

    public Map<String, Object> getDetails() {
      return details;
    }

    public void setDetails(Map<String, Object> details) {
      this.details = details;
    }
  }

  public enum ProcessStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    SKIPPED
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Artifact {
    private ArtifactType type;
    private String format;
    private String uri;

    public ArtifactType getType() {
      return type;
    }

    public void setType(ArtifactType type) {
      this.type = type;
    }

    public String getFormat() {
      return format;
    }

    public void setFormat(String format) {
      this.format = format;
    }

    public String getUri() {
      return uri;
    }

    public void setUri(String uri) {
      this.uri = uri;
    }
  }

  public enum ArtifactType {
    LOG,
    TEST_SET,
    METRICS,
    REPORT,
    OTHER
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class LogSummary {
    private String lastMessage;
    private Integer lineCount;
    private List<String> tail;

    public String getLastMessage() {
      return lastMessage;
    }

    public void setLastMessage(String lastMessage) {
      this.lastMessage = lastMessage;
    }

    public Integer getLineCount() {
      return lineCount;
    }

    public void setLineCount(Integer lineCount) {
      this.lineCount = lineCount;
    }

    public List<String> getTail() {
      return tail;
    }

    public void setTail(List<String> tail) {
      this.tail = tail;
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Timestamps {
    private Instant queuedAt;
    private Instant startedAt;
    private Instant updatedAt;
    private Instant finishedAt;

    public Instant getQueuedAt() {
      return queuedAt;
    }

    public void setQueuedAt(Instant queuedAt) {
      this.queuedAt = queuedAt;
    }

    public Instant getStartedAt() {
      return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
      this.startedAt = startedAt;
    }

    public Instant getUpdatedAt() {
      return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
      this.updatedAt = updatedAt;
    }

    public Instant getFinishedAt() {
      return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
      this.finishedAt = finishedAt;
    }
  }
}
