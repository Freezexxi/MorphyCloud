package com.morphy.worker.job.service;

import Command.MorphyRequester;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;

public class WorkerMorphyRequester extends MorphyRequester {
    private final Path logFilePath;

    public WorkerMorphyRequester() {
        this.lineBuffer = new ArrayList<>();
        try {
            this.logFilePath = Files.createTempFile("morphy-worker-log-", ".txt");
        } catch (IOException e) {
            throw new IllegalStateException("Unable to create worker requester log file.", e);
        }
    }

    @Override
    public void messageAdd(String msg) {
        appendLogLine(msg);
    }

    @Override
    public void errorMessageAdd(String msg) {
        appendLogLine("ERROR: " + msg);
    }

    public void appendLogsTo(Appendable out) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(logFilePath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append(System.lineSeparator());
            }
        }
    }

    public void cleanup() {
        try {
            Files.deleteIfExists(logFilePath);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private void appendLogLine(String msg) {
        String line = (msg == null ? "" : msg) + System.lineSeparator();
        synchronized (this) {
            try {
                Files.writeString(
                    logFilePath,
                    line,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // keep requester robust even if diagnostic logging fails
            }
        }
    }
}
