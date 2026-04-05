package com.morphy.worker.job.service;

import com.morphy.worker.job.config.WorkerProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

@Service
public class WorkspaceService {
  private final WorkerProperties properties;

  public WorkspaceService(WorkerProperties properties) {
    this.properties = properties;
  }

  public Path createWorkspace(String jobId) throws IOException {
    Path root = Path.of(properties.getWorkspaceRoot());
    Path jobDir = root.resolve(jobId);
    Files.createDirectories(jobDir.resolve("uploads"));
    Files.createDirectories(jobDir.resolve("outputs"));
    return jobDir;
  }

  public void cleanupWorkspace(Path workspace) throws IOException {
    if (properties.isKeepWorkspace() || workspace == null || !Files.exists(workspace)) {
      return;
    }
    try (var stream = Files.walk(workspace)) {
      stream.sorted(Comparator.reverseOrder()).forEach(path -> {
        try {
          Files.deleteIfExists(path);
        } catch (IOException e) {
          throw new RuntimeException(e);
        }
      });
    }
  }
}
