package com.morphy.worker.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.ReadChannel;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import com.morphy.worker.job.model.JobStatus;
import com.morphy.worker.job.model.JobTicket;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class JobStorageService {
  private final ObjectMapper objectMapper;
  private final Storage storage;

  public JobStorageService(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    this.storage = StorageOptions.getDefaultInstance().getService();
  }

  public Optional<JobStatus> readStatus(JobTicket ticket) throws IOException {
    BlobId blobId = statusBlobId(ticket);
    var blob = storage.get(blobId);
    if (blob == null || !blob.exists()) {
      return Optional.empty();
    }
    String json = new String(blob.getContent());
    return Optional.of(objectMapper.readValue(json, JobStatus.class));
  }

  public void writeStatus(JobTicket ticket, JobStatus status) throws IOException {
    BlobId blobId = statusBlobId(ticket);
    String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(status);
    BlobInfo blobInfo = BlobInfo.newBuilder(blobId).setContentType("application/json").build();
    storage.create(blobInfo, json.getBytes());
  }

  public Path downloadToPath(String gcsUri, Path destination) throws IOException {
    GcsPath path = GcsPath.parse(gcsUri);
    var blob = storage.get(path.bucket(), path.object());
    if (blob == null || !blob.exists()) {
      throw new IOException("Missing object: " + gcsUri);
    }
    Files.createDirectories(destination.getParent());
    blob.downloadTo(destination);
    return destination;
  }

  public String uploadToPrefix(String outputPrefix, Path localFile, String relativeName) throws IOException {
    GcsPath prefix = GcsPath.parse(outputPrefix);
    String objectName = prefix.object();
    if (!objectName.endsWith("/")) {
      objectName = objectName + "/";
    }
    String fullObject = objectName + relativeName;
    BlobInfo blobInfo = BlobInfo.newBuilder(prefix.bucket(), fullObject)
        .setContentType(Optional.ofNullable(Files.probeContentType(localFile)).orElse("application/octet-stream"))
        .build();
    storage.create(blobInfo, Files.readAllBytes(localFile));
    return "gs://" + prefix.bucket() + "/" + fullObject;
  }

  public boolean downloadFromPrefix(String prefixUri, String relativeName, String destination) {
    try {
        GcsPath prefix = GcsPath.parse(prefixUri);
        String objectName = prefix.object();
        if (!objectName.endsWith("/")) {
          objectName = objectName + "/";
        }
        String fullObject = objectName + relativeName;
        
        var blob = storage.get(prefix.bucket(), fullObject);
        if (blob == null || !blob.exists()) {
          return false;
        }
        
        Path destPath = Path.of(destination);
        Files.createDirectories(destPath.getParent());
        blob.downloadTo(destPath);
        return true;
    } catch (Exception e) {
        return false;
    }
  }

  public boolean existsInPrefix(String prefixUri, String relativeName) {
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectName = prefix.object();
      if (!objectName.endsWith("/")) {
        objectName = objectName + "/";
      }
      String fullObject = objectName + relativeName;
      var blob = storage.get(prefix.bucket(), fullObject);
      return blob != null && blob.exists();
    } catch (Exception e) {
      return false;
    }
  }

  public void deleteFromPrefix(String prefixUri, String relativeName) {
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectName = prefix.object();
      if (!objectName.endsWith("/")) {
        objectName = objectName + "/";
      }
      String fullObject = objectName + relativeName;
      storage.delete(prefix.bucket(), fullObject);
    } catch (Exception ignored) {
      // best effort cleanup
    }
  }

  public void writeTextToPrefix(String prefixUri, String relativeName, String content, String contentType) {
    GcsPath prefix = GcsPath.parse(prefixUri);
    String objectName = prefix.object();
    if (!objectName.endsWith("/")) {
      objectName = objectName + "/";
    }
    String fullObject = objectName + relativeName;
    BlobInfo blobInfo = BlobInfo.newBuilder(prefix.bucket(), fullObject)
        .setContentType(contentType == null || contentType.isBlank() ? "text/plain" : contentType)
        .build();
    storage.create(blobInfo, (content == null ? "" : content).getBytes());
  }

  public Optional<String> readTextFromPrefix(String prefixUri, String relativeName) {
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectName = prefix.object();
      if (!objectName.endsWith("/")) {
        objectName = objectName + "/";
      }
      String fullObject = objectName + relativeName;
      var blob = storage.get(prefix.bucket(), fullObject);
      if (blob == null || !blob.exists()) {
        return Optional.empty();
      }
      return Optional.of(new String(blob.getContent(), StandardCharsets.UTF_8));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public boolean createTextIfAbsentInPrefix(
      String prefixUri,
      String relativeName,
      String content,
      String contentType) {
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectName = prefix.object();
      if (!objectName.endsWith("/")) {
        objectName = objectName + "/";
      }
      String fullObject = objectName + relativeName;
      BlobInfo blobInfo = BlobInfo.newBuilder(prefix.bucket(), fullObject)
          .setContentType(contentType == null || contentType.isBlank() ? "text/plain" : contentType)
          .build();
      storage.create(
          blobInfo,
          (content == null ? "" : content).getBytes(StandardCharsets.UTF_8),
          Storage.BlobTargetOption.doesNotExist());
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public Optional<Long> countJsonArrayItemsFromPrefix(String prefixUri, String relativeName) {
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectName = prefix.object();
      if (!objectName.endsWith("/")) {
        objectName = objectName + "/";
      }
      String fullObject = objectName + relativeName;
      Blob blob = storage.get(prefix.bucket(), fullObject);
      if (blob == null || !blob.exists()) {
        return Optional.empty();
      }
      try (ReadChannel reader = blob.reader();
           InputStream in = Channels.newInputStream(reader);
           com.fasterxml.jackson.core.JsonParser parser = objectMapper.getFactory().createParser(in)) {
        if (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.START_ARRAY) {
          return Optional.empty();
        }
        long count = 0;
        while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_ARRAY) {
          parser.skipChildren();
          count++;
        }
        return Optional.of(count);
      }
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public List<String> listRelativeNamesInPrefix(String prefixUri, String relativePrefix) {
    List<String> results = new ArrayList<>();
    try {
      GcsPath prefix = GcsPath.parse(prefixUri);
      String objectPrefix = prefix.object();
      if (!objectPrefix.endsWith("/")) {
        objectPrefix = objectPrefix + "/";
      }
      String absolutePrefix = objectPrefix + (relativePrefix == null ? "" : relativePrefix);
      for (Blob blob : storage.list(prefix.bucket(), Storage.BlobListOption.prefix(absolutePrefix)).iterateAll()) {
        if (blob == null || blob.getName() == null) {
          continue;
        }
        String name = blob.getName();
        if (name.startsWith(objectPrefix)) {
          results.add(name.substring(objectPrefix.length()));
        }
      }
    } catch (Exception ignored) {
      // best effort listing
    }
    return results;
  }

  private BlobId statusBlobId(JobTicket ticket) {
    String bucket = resolveBucket(ticket);
    String jobId = ticket.getJobId();
    return BlobId.of(bucket, jobId + "/jobs/status.json");
  }

  public String resolveBucket(JobTicket ticket) {
    if (ticket.getExecution() != null && ticket.getExecution().getOutputPrefix() != null) {
      return GcsPath.parse(ticket.getExecution().getOutputPrefix()).bucket();
    }
    List<JobTicket.Upload> uploads = ticket.getUploads();
    if (uploads != null && !uploads.isEmpty() && uploads.get(0).getGcsUri() != null) {
      return GcsPath.parse(uploads.get(0).getGcsUri()).bucket();
    }
    throw new IllegalArgumentException("Cannot resolve bucket for ticket jobId=" + ticket.getJobId());
  }
}
