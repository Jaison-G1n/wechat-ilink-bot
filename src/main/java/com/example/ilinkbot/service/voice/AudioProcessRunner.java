package com.example.ilinkbot.service.voice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AudioProcessRunner {

    public void run(List<String> command, Duration timeout, String operationName) throws IOException, InterruptedException {
        Path outputFile = Files.createTempFile("audio-process-", ".log");
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectErrorStream(true);
        processBuilder.redirectOutput(outputFile.toFile());
        Process process = null;
        try {
            process = processBuilder.start();
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException(operationName + " timed out");
            }
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                throw new IOException(operationName + " failed exitCode=" + exitCode + " output=" + readProcessOutput(outputFile));
            }
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            Files.deleteIfExists(outputFile);
        }
    }

    private String readProcessOutput(Path outputFile) throws IOException {
        if (!Files.exists(outputFile)) {
            return "";
        }
        byte[] output = Files.readAllBytes(outputFile);
        String message = new String(output, StandardCharsets.UTF_8);
        if (message.length() > 500) {
            return message.substring(0, 500);
        }
        return message;
    }
}
