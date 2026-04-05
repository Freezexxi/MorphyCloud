package com.morphy.worker.job.service;

public class JobClaimUnavailableException extends RuntimeException {
  public JobClaimUnavailableException(String message) {
    super(message);
  }
}
