package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.cloud.pubsub.v1.AckReplyConsumer;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.pubsub.v1.ProjectSubscriptionName;
import com.google.pubsub.v1.PubsubMessage;
import com.morphy.worker.job.config.WorkerProperties;
import com.morphy.worker.job.model.JobStatus;
import com.morphy.worker.job.model.JobTicket;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class TicketSubscriber {
  private static final Logger LOG = LoggerFactory.getLogger(TicketSubscriber.class);

  private final WorkerProperties properties;
  private final ObjectMapper objectMapper;
  private final JobProcessor jobProcessor;
  private final JobStorageService storageService;
  private volatile Subscriber subscriber;

  public TicketSubscriber(
      WorkerProperties properties,
      ObjectMapper objectMapper,
      JobProcessor jobProcessor,
      JobStorageService storageService) {
    this.properties = properties;
    this.objectMapper = objectMapper;
    this.jobProcessor = jobProcessor;
    this.storageService = storageService;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    if (!properties.isSubscriberEnabled()) {
      LOG.info("event=subscriber.disabled");
      return;
    }
    if (subscriber != null) {
      return;
    }
    ProjectSubscriptionName subscriptionName =
        ProjectSubscriptionName.of(properties.getProjectId(), properties.getSubscriptionId());
    try {
      String emulatorHost = System.getenv("PUBSUB_EMULATOR_HOST");
      Subscriber.Builder builder = Subscriber.newBuilder(subscriptionName, this::receiveMessage);
      if (emulatorHost != null && !emulatorHost.isBlank()) {
        ManagedChannel channel = ManagedChannelBuilder.forTarget(emulatorHost).usePlaintext().build();
        builder
            .setChannelProvider(
                com.google.api.gax.rpc.FixedTransportChannelProvider.create(
                    GrpcTransportChannel.create(channel)))
            .setCredentialsProvider(NoCredentialsProvider.create());
        LOG.info("event=subscriber.emulator.enabled host={}", emulatorHost);
      }
      subscriber = builder.build();
      subscriber.startAsync().awaitRunning();
      LOG.info(
          "event=subscriber.started projectId={} subscriptionId={}",
          properties.getProjectId(),
          properties.getSubscriptionId());
    } catch (Exception e) {
      LOG.error(
          "event=subscriber.start.failed projectId={} subscriptionId={} error={}",
          properties.getProjectId(),
          properties.getSubscriptionId(),
          e.getMessage(),
          e);
      subscriber = null;
    }
  }

  private void receiveMessage(PubsubMessage message, AckReplyConsumer consumer) {
    JobTicket ticket = null;
    try {
      ticket = objectMapper.readValue(message.getData().toByteArray(), JobTicket.class);
      if (ticket.getJobId() == null || ticket.getJobId().isBlank()) {
        throw new IllegalArgumentException("Missing jobId in ticket");
      }
      if (isTerminalState(ticket)) {
        LOG.info("event=subscriber.message.terminal_skip jobId={} action={}", ticket.getJobId(), ticket.getAction());
        consumer.ack();
        return;
      }
      if (!shouldRunOnThisWorker(ticket)) {
        LOG.info(
            "event=subscriber.message.shard_mismatch jobId={} workerShard={} requiredShard={} action={}",
            ticket.getJobId(),
            properties.getShardTag(),
            stringParam(ticket, "requiredShard", ""),
            ticket.getAction());
        // Acknowledge mismatched shard tickets to avoid redelivery storms when subscriptions fan out.
        consumer.ack();
        return;
      }
      int deliveryAttempt = incrementRetryAttempt(ticket);
      if (deliveryAttempt > properties.getMaxDeliveryAttempts()) {
        if (isRunningState(ticket)) {
          LOG.info(
              "event=subscriber.message.retry_exhausted_while_running_skip messageId={} jobId={} deliveryAttempt={} maxAttempts={}",
              message.getMessageId(),
              ticket.getJobId(),
              deliveryAttempt,
              properties.getMaxDeliveryAttempts());
          clearRetryAttempt(ticket);
          consumer.ack();
          return;
        }
        jobProcessor.markRetryExhausted(
            ticket,
            deliveryAttempt,
            properties.getMaxDeliveryAttempts());
        clearRetryAttempt(ticket);
        consumer.ack();
        return;
      }
      jobProcessor.process(ticket);
      clearRetryAttempt(ticket);
      consumer.ack();
    } catch (Throwable e) {
      if (e instanceof JobClaimUnavailableException) {
        if (ticket != null) {
          clearRetryAttempt(ticket);
        }
        boolean running = ticket != null && isRunningState(ticket);
        if (running) {
          LOG.info(
              "event=subscriber.message.claim_unavailable_ack_running messageId={} jobId={} error={}",
              message.getMessageId(),
              ticket.getJobId(),
              e.getMessage());
          consumer.ack();
        } else {
          LOG.info(
              "event=subscriber.message.claim_unavailable_retry messageId={} jobId={} error={}",
              message.getMessageId(),
              ticket == null ? null : ticket.getJobId(),
              e.getMessage());
          consumer.nack();
        }
        return;
      }
      LOG.error("event=subscriber.message.failed messageId={} error={}", message.getMessageId(), e.toString(), e);
      if (ticket != null) {
        try {
          jobProcessor.markFatalFailure(ticket, e);
        } catch (Throwable markError) {
          LOG.error(
              "event=subscriber.message.mark_failed_error messageId={} jobId={} error={}",
              message.getMessageId(),
              ticket.getJobId(),
              markError.toString(),
              markError);
        }
      }
      if (e instanceof Error) {
        consumer.ack();
      } else {
        consumer.nack();
      }
    }
  }

  private boolean shouldRunOnThisWorker(JobTicket ticket) {
    String requiredShard = stringParam(ticket, "requiredShard", "");
    String jobType = stringParam(ticket, "jobType", "");
    if (requiredShard.isBlank() && !jobType.isBlank()) {
      requiredShard = jobType;
    }
    if (requiredShard.isBlank()) {
      return true;
    }
    return requiredShard.equalsIgnoreCase(properties.getShardTag());
  }

  private String stringParam(JobTicket ticket, String key, String defaultValue) {
    if (ticket == null || ticket.getParams() == null || !ticket.getParams().containsKey(key)) {
      return defaultValue;
    }
    Object value = ticket.getParams().get(key);
    return value == null ? defaultValue : String.valueOf(value);
  }

  private boolean isTerminalState(JobTicket ticket) {
    try {
      var maybe = storageService.readStatus(ticket);
      if (maybe.isEmpty()) {
        return false;
      }
      JobStatus.State state = maybe.get().getState();
      return state == JobStatus.State.COMPLETED || state == JobStatus.State.DONE || state == JobStatus.State.FAILED;
    } catch (Exception ignored) {
      return false;
    }
  }

  private boolean isRunningState(JobTicket ticket) {
    try {
      var maybe = storageService.readStatus(ticket);
      if (maybe.isEmpty()) {
        return false;
      }
      JobStatus.State state = maybe.get().getState();
      return state == JobStatus.State.RUNNING || state == JobStatus.State.QUEUED;
    } catch (Exception ignored) {
      return false;
    }
  }

  private int incrementRetryAttempt(JobTicket ticket) {
    String prefix = outputPrefix(ticket);
    if (prefix == null) {
      return 1;
    }
    String marker = retryMarkerName(ticket);
    int current = 0;
    try {
      String text = storageService.readTextFromPrefix(prefix, marker).orElse("").trim();
      if (!text.isBlank()) {
        Map<?, ?> payload = objectMapper.readValue(text, Map.class);
        Object value = payload.get("attempt");
        if (value != null) {
          current = Integer.parseInt(String.valueOf(value));
        }
      }
    } catch (Exception ignored) {
      current = 0;
    }
    int next = current + 1;
    try {
      Map<String, Object> payload = new HashMap<>();
      payload.put("attempt", next);
      payload.put("updatedAt", java.time.Instant.now().toString());
      payload.put("jobId", ticket.getJobId());
      payload.put("action", ticket.getAction() == null ? null : ticket.getAction().name());
      storageService.writeTextToPrefix(prefix, marker, objectMapper.writeValueAsString(payload), "application/json");
    } catch (Exception e) {
      LOG.warn("event=subscriber.retry_counter.write_failed jobId={} error={}", ticket.getJobId(), e.getMessage());
    }
    return next;
  }

  private void clearRetryAttempt(JobTicket ticket) {
    String prefix = outputPrefix(ticket);
    if (prefix == null) {
      return;
    }
    storageService.deleteFromPrefix(prefix, retryMarkerName(ticket));
  }

  private String outputPrefix(JobTicket ticket) {
    if (ticket == null || ticket.getExecution() == null || ticket.getExecution().getOutputPrefix() == null) {
      return null;
    }
    return ticket.getExecution().getOutputPrefix();
  }

  private String retryMarkerName(JobTicket ticket) {
    String action = ticket.getAction() == null ? "UNKNOWN" : ticket.getAction().name();
    String stepAction = stringParam(ticket, "stepAction", "");
    String idempotency = stringParam(ticket, "idempotencyKey", "");
    String suffix = action + ":" + stepAction + ":" + idempotency;
    return "retries/" + Integer.toHexString(suffix.hashCode()) + ".json";
  }

  @PreDestroy
  public void stop() {
    if (subscriber != null) {
      subscriber.stopAsync();
      LOG.info("event=subscriber.stopped");
    }
  }
}
