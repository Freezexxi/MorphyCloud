package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.core.ApiFuture;
import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.pubsub.v1.ProjectTopicName;
import com.google.pubsub.v1.PubsubMessage;
import com.google.protobuf.ByteString;
import com.morphy.worker.job.config.WorkerProperties;
import com.morphy.worker.job.model.JobTicket;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class TicketPublisherService {
  private static final Logger LOG = LoggerFactory.getLogger(TicketPublisherService.class);

  private final WorkerProperties properties;
  private final ObjectMapper objectMapper;

  public TicketPublisherService(WorkerProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public String publish(JobTicket ticket) throws Exception {
    ProjectTopicName topicName =
        ProjectTopicName.of(properties.getProjectId(), properties.getTopicId());
    Publisher publisher = null;
    ManagedChannel channel = null;
    try {
      Publisher.Builder builder = Publisher.newBuilder(topicName);
      String emulatorHost = System.getenv("PUBSUB_EMULATOR_HOST");
      if (emulatorHost != null && !emulatorHost.isBlank()) {
        channel = ManagedChannelBuilder.forTarget(emulatorHost).usePlaintext().build();
        builder
            .setChannelProvider(
                com.google.api.gax.rpc.FixedTransportChannelProvider.create(
                    GrpcTransportChannel.create(channel)))
            .setCredentialsProvider(NoCredentialsProvider.create());
      }
      publisher = builder.build();
      byte[] payload = objectMapper.writeValueAsBytes(ticket);
      String requiredShard = stringParam(ticket, "requiredShard");
      String jobType = stringParam(ticket, "jobType");
      PubsubMessage.Builder messageBuilder =
          PubsubMessage.newBuilder().setData(ByteString.copyFrom(payload));
      if (!requiredShard.isBlank()) {
        messageBuilder.putAttributes("required_shard", requiredShard);
      }
      if (!jobType.isBlank()) {
        messageBuilder.putAttributes("job_type", jobType);
      }
      if (ticket.getJobId() != null && !ticket.getJobId().isBlank()) {
        messageBuilder.putAttributes("job_id", ticket.getJobId());
      }
      PubsubMessage message = messageBuilder.build();
      ApiFuture<String> future = publisher.publish(message);
      String messageId = future.get();
      LOG.info("event=publisher.ticket.published jobId={} messageId={}", ticket.getJobId(), messageId);
      return messageId;
    } finally {
      if (publisher != null) {
        publisher.shutdown();
      }
      if (channel != null) {
        channel.shutdownNow();
      }
    }
  }

  private String stringParam(JobTicket ticket, String key) {
    if (ticket == null || ticket.getParams() == null || !ticket.getParams().containsKey(key)) {
      return "";
    }
    Object value = ticket.getParams().get(key);
    return value == null ? "" : String.valueOf(value).trim();
  }
}
