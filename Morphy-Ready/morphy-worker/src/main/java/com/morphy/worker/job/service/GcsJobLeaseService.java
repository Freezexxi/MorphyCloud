package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.StorageOptions;
import com.morphy.worker.job.config.WorkerProperties;
import com.morphy.worker.job.model.JobTicket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Service
@Primary
public class GcsJobLeaseService implements JobLeaseService {
  private static final Logger LOG = LoggerFactory.getLogger(GcsJobLeaseService.class);
  private final Storage storage;
  private final JobStorageService storageService;
  private final WorkerProperties properties;
  private final ObjectMapper objectMapper;

  @org.springframework.beans.factory.annotation.Autowired
  public GcsJobLeaseService(
      JobStorageService storageService,
      WorkerProperties properties,
      ObjectMapper objectMapper) {
    this.storage = StorageOptions.getDefaultInstance().getService();
    this.storageService = storageService;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  // Constructor for testing
  GcsJobLeaseService(
      Storage storage,
      JobStorageService storageService,
      WorkerProperties properties,
      ObjectMapper objectMapper) {
    this.storage = storage;
    this.storageService = storageService;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Override
  public boolean tryClaim(JobTicket ticket, String workerId) {
    BlobId blobId = lockBlobId(ticket);
    try {
      createNewLease(blobId, workerId, null);
      LOG.info("event=job.lease.claim.success jobId={} workerId={}", ticket.getJobId(), workerId);
      return true;
    } catch (StorageException e) {
      if (e.getCode() == 412) {
        return tryStealExpiredLease(ticket, workerId, blobId);
      }
      LOG.error("event=job.lease.claim.error jobId={} workerId={} code={} error={}", 
          ticket.getJobId(), workerId, e.getCode(), e.getMessage());
      return false; // Fail safe
    } catch (Exception e) {
      LOG.error("event=job.lease.claim.error jobId={} workerId={} error={}", 
          ticket.getJobId(), workerId, e.getMessage());
      return false;
    }
  }

  @Override
  public boolean renew(JobTicket ticket, String workerId) {
    try {
      BlobId blobId = lockBlobId(ticket);
      Blob blob = storage.get(blobId);
      if (blob == null || !blob.exists()) {
        LOG.warn("event=job.lease.renew.missing jobId={} workerId={}", ticket.getJobId(), workerId);
        return false;
      }
      LeasePayload existing = parseLease(blob);
      if (existing.workerId != null && !existing.workerId.isBlank() && !workerId.equals(existing.workerId)) {
        LOG.warn(
            "event=job.lease.renew.owner_mismatch jobId={} expectedWorkerId={} actualWorkerId={}",
            ticket.getJobId(),
            existing.workerId,
            workerId);
        return false;
      }
      createNewLease(blobId, workerId, blob.getGeneration());
      LOG.debug("event=job.lease.renew.success jobId={} workerId={}", ticket.getJobId(), workerId);
      return true;
    } catch (Exception e) {
      LOG.warn("event=job.lease.renew.error jobId={} workerId={} error={}",
          ticket == null ? null : ticket.getJobId(), workerId, e.getMessage());
      return false;
    }
  }

  @Override
  public void release(JobTicket ticket, String workerId) {
    try {
      BlobId blobId = lockBlobId(ticket);
      boolean deleted = storage.delete(blobId);
      if (deleted) {
        LOG.info("event=job.lease.release.success jobId={} workerId={}", ticket.getJobId(), workerId);
      } else {
        LOG.warn("event=job.lease.release.missing jobId={} workerId={}", ticket.getJobId(), workerId);
      }
    } catch (Exception e) {
      LOG.error("event=job.lease.release.error jobId={} workerId={} error={}", 
          ticket.getJobId(), workerId, e.getMessage());
    }
  }

  private BlobId lockBlobId(JobTicket ticket) {
    String bucket = storageService.resolveBucket(ticket);
    String lockKey = lockKey(ticket);
    return BlobId.of(bucket, lockKey + "/jobs/lock.json");
  }

  private String lockKey(JobTicket ticket) {
    if (ticket != null && ticket.getParams() != null) {
      Object value = ticket.getParams().get("lockKey");
      if (value != null) {
        String text = String.valueOf(value).trim();
        if (!text.isBlank()) {
          return text;
        }
      }
    }
    return ticket.getJobId();
  }

  private boolean tryStealExpiredLease(JobTicket ticket, String workerId, BlobId blobId) {
    try {
      Blob existing = storage.get(blobId);
      if (existing == null || !existing.exists()) {
        createNewLease(blobId, workerId, null);
        LOG.info("event=job.lease.claim.success_after_missing jobId={} workerId={}", ticket.getJobId(), workerId);
        return true;
      }
      LeasePayload payload = parseLease(existing);
      Instant now = Instant.now();
      if (payload.expiresAt != null && now.isBefore(payload.expiresAt)) {
        LOG.info(
            "event=job.lease.claim.conflict_active jobId={} workerId={} owner={} expiresAt={}",
            ticket.getJobId(),
            workerId,
            payload.workerId,
            payload.expiresAt);
        return false;
      }
      boolean deleted =
          storage.delete(
              blobId,
              Storage.BlobSourceOption.generationMatch(existing.getGeneration()));
      if (!deleted) {
        LOG.info(
            "event=job.lease.claim.steal_race jobId={} workerId={} owner={}",
            ticket.getJobId(),
            workerId,
            payload.workerId);
        return false;
      }
      createNewLease(blobId, workerId, null);
      LOG.warn(
          "event=job.lease.claim.stolen jobId={} newWorkerId={} previousWorkerId={} previousExpiresAt={}",
          ticket.getJobId(),
          workerId,
          payload.workerId,
          payload.expiresAt);
      return true;
    } catch (StorageException e) {
      if (e.getCode() == 412) {
        return false;
      }
      LOG.error(
          "event=job.lease.claim.steal_error jobId={} workerId={} code={} error={}",
          ticket == null ? null : ticket.getJobId(),
          workerId,
          e.getCode(),
          e.getMessage());
      return false;
    } catch (Exception e) {
      LOG.error(
          "event=job.lease.claim.steal_error jobId={} workerId={} error={}",
          ticket == null ? null : ticket.getJobId(),
          workerId,
          e.getMessage());
      return false;
    }
  }

  private void createNewLease(BlobId blobId, String workerId, Long generationMatch) throws Exception {
    BlobInfo blobInfo = BlobInfo.newBuilder(blobId).setContentType("application/json").build();
    Instant now = Instant.now();
    long ttlMs = properties.getLeaseTimeoutMs() <= 0 ? 1260000L : properties.getLeaseTimeoutMs();
    Map<String, Object> payload = new HashMap<>();
    payload.put("workerId", workerId);
    payload.put("claimedAt", now.toString());
    payload.put("heartbeatAt", now.toString());
    payload.put("expiresAt", now.plusMillis(ttlMs).toString());
    byte[] bytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
    if (generationMatch == null) {
      storage.create(blobInfo, bytes, Storage.BlobTargetOption.doesNotExist());
      return;
    }
    storage.create(blobInfo, bytes, Storage.BlobTargetOption.generationMatch(generationMatch));
  }

  private LeasePayload parseLease(Blob blob) {
    LeasePayload payload = new LeasePayload();
    try {
      byte[] data = blob.getContent();
      if (data == null || data.length == 0) {
        return payload;
      }
      Map<?, ?> parsed = objectMapper.readValue(data, Map.class);
      Object worker = parsed.get("workerId");
      payload.workerId = worker == null ? null : String.valueOf(worker);
      payload.expiresAt = parseInstant(parsed.get("expiresAt"));
      return payload;
    } catch (Exception ignored) {
      return payload;
    }
  }

  private Instant parseInstant(Object raw) {
    if (raw == null) {
      return null;
    }
    try {
      return Instant.parse(String.valueOf(raw));
    } catch (Exception e) {
      return null;
    }
  }

  private static class LeasePayload {
    String workerId;
    Instant expiresAt;
  }
}
