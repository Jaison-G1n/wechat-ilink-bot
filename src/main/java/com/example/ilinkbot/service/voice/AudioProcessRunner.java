package com.example.ilinkbot.service.voice;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AudioProcessRunner {

    private static final int MAX_CAPTURE_BYTES = 1024 * 1024;
    private static final int MAX_ERROR_CHARACTERS = 500;

    public void run(List<String> command, Duration timeout, String operationName) throws IOException, InterruptedException {
        runForOutput(command, timeout, operationName, null);
    }

    public void run(
            List<String> command,
            Duration timeout,
            String operationName,
            Path workingDirectory
    ) throws IOException, InterruptedException {
        runForOutput(command, timeout, operationName, workingDirectory);
    }

    public String runForOutput(
            List<String> command,
            Duration timeout,
            String operationName,
            Path workingDirectory
    ) throws IOException, InterruptedException {
        Path outputFile = Files.createTempFile("audio-process-", ".log");
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            processBuilder.directory(workingDirectory.toFile());
        }
        processBuilder.redirectErrorStream(true);
        processBuilder.redirectOutput(outputFile.toFile());
        Process process = null;
        try {
            process = processBuilder.start();
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                destroyProcessTree(process);
                throw new IOException(operationName + " timed out");
            }
            int exitCode = process.exitValue();
            String output = readProcessOutput(outputFile, MAX_CAPTURE_BYTES);
            if (exitCode != 0) {
                throw new IOException(operationName + " failed exitCode=" + exitCode + " output=" + summarize(output));
            }
            return output;
        } finally {
            if (process != null && process.isAlive()) {
                destroyProcessTree(process);
            }
            deleteOutputFile(outputFile);
        }
    }

    private void destroyProcessTree(Process process) {
        List<ProcessHandle> descendants = new ArrayList<>();
        process.descendants().forEach(descendants::add);
        for (int index = descendants.size() - 1; index >= 0; index--) {
            descendants.get(index).destroyForcibly();
        }
        process.destroyForcibly();
        try {
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String readProcessOutput(Path outputFile, int maxBytes) throws IOException {
        if (!Files.exists(outputFile)) {
            return "";
        }
        try (InputStream input = Files.newInputStream(outputFile)) {
            return new String(input.readNBytes(maxBytes), StandardCharsets.UTF_8);
        }
    }

    private String summarize(String output) {
        return output.length() <= MAX_ERROR_CHARACTERS ? output : output.substring(0, MAX_ERROR_CHARACTERS);
    }

    private void deleteOutputFile(Path outputFile) {
        for (int attempt = 0; attempt < 5; attempt++) {
            try {
                if (Files.deleteIfExists(outputFile) || !Files.exists(outputFile)) {
                    return;
                }
            } catch (IOException ignored) {
                try {
                    Thread.sleep(25L * (attempt + 1));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        outputFile.toFile().deleteOnExit();
        log.warn("Process output cleanup deferred operation=temporary-process-output");
    }
}
