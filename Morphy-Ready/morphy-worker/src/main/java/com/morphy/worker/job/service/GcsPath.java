package com.morphy.worker.job.service;

public record GcsPath(String bucket, String object) {
  public static GcsPath parse(String gcsUri) {
    if (gcsUri == null || !gcsUri.startsWith("gs://")) {
      throw new IllegalArgumentException("Invalid gcsUri: " + gcsUri);
    }
    String body = gcsUri.substring("gs://".length());
    int slash = body.indexOf('/');
    if (slash < 0 || slash == body.length() - 1) {
      throw new IllegalArgumentException("Invalid gcsUri: " + gcsUri);
    }
    String bucket = body.substring(0, slash);
    String object = body.substring(slash + 1);
    return new GcsPath(bucket, object);
  }
}
