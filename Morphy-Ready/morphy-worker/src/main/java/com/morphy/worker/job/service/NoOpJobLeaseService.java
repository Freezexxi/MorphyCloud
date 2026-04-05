package com.morphy.worker.job.service;

import com.morphy.worker.job.model.JobTicket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class NoOpJobLeaseService implements JobLeaseService {
  private static final Logger LOG = LoggerFactory.getLogger(NoOpJobLeaseService.class);

  @Override
  public boolean tryClaim(JobTicket ticket, String workerId) {
    LOG.info("event=job.lease.claim.stub jobId={} workerId={}", ticket.getJobId(), workerId);
    return true;
  }

  @Override
  public boolean renew(JobTicket ticket, String workerId) {
    LOG.debug("event=job.lease.renew.stub jobId={} workerId={}", ticket.getJobId(), workerId);
    return true;
  }

  @Override
  public void release(JobTicket ticket, String workerId) {
    LOG.info("event=job.lease.release.stub jobId={} workerId={}", ticket.getJobId(), workerId);
  }
}
