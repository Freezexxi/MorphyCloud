package com.morphy.worker.job.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class JobTicket {
  private String version;
  private String jobId;
  private Instant createdAt;
  private String preset;
  private JobAction action;
  private Map<String, Object> params;
  private List<Upload> uploads;
  private Execution execution;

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

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public String getPreset() {
    return preset;
  }

  public void setPreset(String preset) {
    this.preset = preset;
  }

  public JobAction getAction() {
    return action;
  }

  public void setAction(JobAction action) {
    this.action = action;
  }

  public Map<String, Object> getParams() {
    return params;
  }

  public void setParams(Map<String, Object> params) {
    this.params = params;
  }

  public List<Upload> getUploads() {
    return uploads;
  }

  public void setUploads(List<Upload> uploads) {
    this.uploads = uploads;
  }

  public Execution getExecution() {
    return execution;
  }

  public void setExecution(Execution execution) {
    this.execution = execution;
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Upload {
    private String uploadId;
    private UploadKind kind;
    private String filename;
    private String gcsUri;

    public String getUploadId() {
      return uploadId;
    }

    public void setUploadId(String uploadId) {
      this.uploadId = uploadId;
    }

    public UploadKind getKind() {
      return kind;
    }

    public void setKind(UploadKind kind) {
      this.kind = kind;
    }

    public String getFilename() {
      return filename;
    }

    public void setFilename(String filename) {
      this.filename = filename;
    }

    public String getGcsUri() {
      return gcsUri;
    }

    public void setGcsUri(String gcsUri) {
      this.gcsUri = gcsUri;
    }
  }

  public enum UploadKind {
    SPEC_JAR,
    SPEC_CLASS,
    DATA_CSV,
    DATA_FILE
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public static class Execution {
    private DiscoveryMode discoveryMode;
    private String workspacePrefix;
    private String outputPrefix;

    public DiscoveryMode getDiscoveryMode() {
      return discoveryMode;
    }

    public void setDiscoveryMode(DiscoveryMode discoveryMode) {
      this.discoveryMode = discoveryMode;
    }

    public String getWorkspacePrefix() {
      return workspacePrefix;
    }

    public void setWorkspacePrefix(String workspacePrefix) {
      this.workspacePrefix = workspacePrefix;
    }

    public String getOutputPrefix() {
      return outputPrefix;
    }

    public void setOutputPrefix(String outputPrefix) {
      this.outputPrefix = outputPrefix;
    }
  }

  public enum DiscoveryMode {
    AUTO,
    EXPLICIT
  }

  public enum JobAction {
    ANALYZE_SPEC,
    CHECK_METAMORPHISMS,
    FILTER,
    EXECUTE,
    MEASURE,
    SAVE_STATE,
    LOAD_STATE,
    MAKE_SEEDS,
    MUTATE,
    DIRECTED_WALK,
    RANDOM_WALK,
    RANDOM_TARGET,
    GA_OPTIMIZE_FILTER,
    GA_OPTIMIZE_WEAKEST_REMOVAL,
    GA_OPTIMIZE_RANDOM_REMOVAL,
    GA_OPTIMIZE_STRONGEST_MUTATE
  }
}
