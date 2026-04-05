package com.morphy.worker.job.service;

import com.morphy.worker.job.model.JobTicket;

public interface JobLeaseService {
  boolean tryClaim(JobTicket ticket, String workerId);

  boolean renew(JobTicket ticket, String workerId);

  void release(JobTicket ticket, String workerId);
}
