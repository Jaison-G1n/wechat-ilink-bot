package com.example.ilinkbot.service.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioProcessRunnerTests {

    @TempDir
    Path directory;

    @Test
    void capturesOutputAndUsesRequestedWorkingDirectory() throws Exception {
        AudioProcessRunner runner = new AudioProcessRunner();

        String output = runner.runForOutput(command("pwd"), Duration.ofSeconds(5), "fixture", directory);

        assertThat(Path.of(output.trim())).isEqualTo(directory.toAbsolutePath());
    }

    @Test
    void timeoutTerminatesTheProcess() {
        AudioProcessRunner runner = new AudioProcessRunner();

        assertThatThrownBy(() -> runner.runForOutput(
                command("sleep"),
                Duration.ofMillis(100),
                "fixture",
                directory
        )).isInstanceOf(IOException.class).hasMessageContaining("timed out");
    }

    @Test
    void capturedOutputIsBounded() throws Exception {
        AudioProcessRunner runner = new AudioProcessRunner();

        String output = runner.runForOutput(command("noisy"), Duration.ofSeconds(5), "fixture", directory);

        assertThat(output).hasSize(1024 * 1024);
    }

    private List<String> command(String action) {
        String executable = Path.of(
                System.getProperty("java.home"),
                "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java"
        ).toString();
        String classPath = Path.of("target", "test-classes").toAbsolutePath().toString();
        return List.of(executable, "-cp", classPath, AudioProcessRunnerFixture.class.getName(), action);
    }
}

class AudioProcessRunnerFixture {

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "sleep".equals(args[0])) {
            Thread.sleep(30_000);
            return;
        }
        if (args.length > 0 && "noisy".equals(args[0])) {
            System.out.print("x".repeat(2 * 1024 * 1024));
            return;
        }
        System.out.print(Path.of("").toAbsolutePath());
    }
}
