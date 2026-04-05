package com.morphy.worker.job.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "morphy.worker")
public class WorkerProperties {
  private boolean subscriberEnabled = true;
  private String projectId = "morphy-local";
  private String subscriptionId = "morphy-worker-sub";
  private String topicId = "morphy-jobs";
  private String workerId = "worker-local";
  private String workspaceRoot = System.getProperty("java.io.tmpdir") + "/morphy";
  private boolean keepWorkspace = false;
  private int maxDeliveryAttempts = 5;
  private long defaultStepTimeoutMs = 300000;
  private long leaseTimeoutMs = 1260000;
  private long leaseHeartbeatMs = 60000;
  private String shardTag = "default";
  private int warnPoolSize = 200000;
  private int maxPoolSize = 300000;
  private int executeChunkSize = 50000;
  private int statusMaxIterations = 100;
  private int statusMaxProducedIds = 50;
  private int statusMaxFailures = 50;
  private boolean statusPersistFullIterations = true;
  private boolean diagnosticsEnabled = false;
  private boolean parallelExecuteEnabled = true;
  private int parallelExecuteThreshold = 100000;
  private int parallelExecuteShardSize = 100000;

  public boolean isSubscriberEnabled() {
    return subscriberEnabled;
  }

  public void setSubscriberEnabled(boolean subscriberEnabled) {
    this.subscriberEnabled = subscriberEnabled;
  }

  public String getProjectId() {
    return projectId;
  }

  public void setProjectId(String projectId) {
    this.projectId = projectId;
  }

  public String getSubscriptionId() {
    return subscriptionId;
  }

  public void setSubscriptionId(String subscriptionId) {
    this.subscriptionId = subscriptionId;
  }

  public String getTopicId() {
    return topicId;
  }

  public void setTopicId(String topicId) {
    this.topicId = topicId;
  }

  public String getWorkerId() {
    return workerId;
  }

  public void setWorkerId(String workerId) {
    this.workerId = workerId;
  }

  public String getWorkspaceRoot() {
    return workspaceRoot;
  }

  public void setWorkspaceRoot(String workspaceRoot) {
    this.workspaceRoot = workspaceRoot;
  }

  public boolean isKeepWorkspace() {
    return keepWorkspace;
  }

  public void setKeepWorkspace(boolean keepWorkspace) {
    this.keepWorkspace = keepWorkspace;
  }

  public int getMaxDeliveryAttempts() {
    return maxDeliveryAttempts;
  }

  public void setMaxDeliveryAttempts(int maxDeliveryAttempts) {
    this.maxDeliveryAttempts = maxDeliveryAttempts;
  }

  public long getDefaultStepTimeoutMs() {
    return defaultStepTimeoutMs;
  }

  public void setDefaultStepTimeoutMs(long defaultStepTimeoutMs) {
    this.defaultStepTimeoutMs = defaultStepTimeoutMs;
  }

  public long getLeaseTimeoutMs() {
    return leaseTimeoutMs;
  }

  public void setLeaseTimeoutMs(long leaseTimeoutMs) {
    this.leaseTimeoutMs = leaseTimeoutMs;
  }

  public long getLeaseHeartbeatMs() {
    return leaseHeartbeatMs;
  }

  public void setLeaseHeartbeatMs(long leaseHeartbeatMs) {
    this.leaseHeartbeatMs = leaseHeartbeatMs;
  }

  public String getShardTag() {
    return shardTag;
  }

  public void setShardTag(String shardTag) {
    this.shardTag = shardTag;
  }

  public int getWarnPoolSize() {
    return warnPoolSize;
  }

  public void setWarnPoolSize(int warnPoolSize) {
    this.warnPoolSize = warnPoolSize;
  }

  public int getMaxPoolSize() {
    return maxPoolSize;
  }

  public void setMaxPoolSize(int maxPoolSize) {
    this.maxPoolSize = maxPoolSize;
  }

  public int getExecuteChunkSize() {
    return executeChunkSize;
  }

  public void setExecuteChunkSize(int executeChunkSize) {
    this.executeChunkSize = executeChunkSize;
  }

  public int getStatusMaxIterations() {
    return statusMaxIterations;
  }

  public void setStatusMaxIterations(int statusMaxIterations) {
    this.statusMaxIterations = statusMaxIterations;
  }

  public int getStatusMaxProducedIds() {
    return statusMaxProducedIds;
  }

  public void setStatusMaxProducedIds(int statusMaxProducedIds) {
    this.statusMaxProducedIds = statusMaxProducedIds;
  }

  public int getStatusMaxFailures() {
    return statusMaxFailures;
  }

  public void setStatusMaxFailures(int statusMaxFailures) {
    this.statusMaxFailures = statusMaxFailures;
  }

  public boolean isStatusPersistFullIterations() {
    return statusPersistFullIterations;
  }

  public void setStatusPersistFullIterations(boolean statusPersistFullIterations) {
    this.statusPersistFullIterations = statusPersistFullIterations;
  }

  public boolean isDiagnosticsEnabled() {
    return diagnosticsEnabled;
  }

  public void setDiagnosticsEnabled(boolean diagnosticsEnabled) {
    this.diagnosticsEnabled = diagnosticsEnabled;
  }

  public boolean isParallelExecuteEnabled() {
    return parallelExecuteEnabled;
  }

  public void setParallelExecuteEnabled(boolean parallelExecuteEnabled) {
    this.parallelExecuteEnabled = parallelExecuteEnabled;
  }

  public int getParallelExecuteThreshold() {
    return parallelExecuteThreshold;
  }

  public void setParallelExecuteThreshold(int parallelExecuteThreshold) {
    this.parallelExecuteThreshold = parallelExecuteThreshold;
  }

  public int getParallelExecuteShardSize() {
    return parallelExecuteShardSize;
  }

  public void setParallelExecuteShardSize(int parallelExecuteShardSize) {
    this.parallelExecuteShardSize = parallelExecuteShardSize;
  }
}
