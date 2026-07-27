package com.example.ilinkbot.service.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.ilinkbot.config.LoginBrowserProperties;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoginQrBrowserServiceTest {

    @TempDir
    Path tempDirectory;

    @Test
    void opensQrCodeInDedicatedBrowserAndClosesItWhenLoginCompletes() throws Exception {
        LoginBrowserProperties properties = enabledProperties();
        AtomicReference<List<String>> launchedCommand = new AtomicReference<>();
        FakeProcess process = new FakeProcess();
        Path profileDirectory = tempDirectory.resolve("profile");
        LoginQrBrowserService service = new LoginQrBrowserService(
                properties,
                command -> {
                    launchedCommand.set(List.copyOf(command));
                    return process;
                },
                () -> Files.createDirectory(profileDirectory)
        );

        service.beginLogin();
        service.open("https://liteapp.weixin.qq.com/q/example");

        List<String> command = launchedCommand.get();
        assertNotNull(command);
        assertEquals("browser.exe", command.getFirst());
        assertTrue(command.contains("--app=https://liteapp.weixin.qq.com/q/example"));
        assertTrue(command.stream().anyMatch(value -> value.startsWith("--user-data-dir=")));
        assertTrue(process.isAlive());

        service.completeLogin("login-success");

        assertFalse(process.isAlive());
        assertFalse(Files.exists(profileDirectory));
    }

    @Test
    void doesNotOpenBrowserWhenLoginFinishedBeforeQrCodeWasReturned() {
        LoginBrowserProperties properties = enabledProperties();
        AtomicReference<List<String>> launchedCommand = new AtomicReference<>();
        LoginQrBrowserService service = new LoginQrBrowserService(
                properties,
                command -> {
                    launchedCommand.set(command);
                    return new FakeProcess();
                },
                () -> tempDirectory.resolve("unused")
        );

        service.beginLogin();
        service.completeLogin("login-success");
        service.open("https://liteapp.weixin.qq.com/q/example");

        assertNull(launchedCommand.get());
    }

    @Test
    void rejectsNonHttpQrCodeUrl() {
        LoginBrowserProperties properties = enabledProperties();
        AtomicReference<List<String>> launchedCommand = new AtomicReference<>();
        LoginQrBrowserService service = new LoginQrBrowserService(
                properties,
                command -> {
                    launchedCommand.set(command);
                    return new FakeProcess();
                },
                () -> tempDirectory.resolve("unused")
        );

        service.beginLogin();
        service.open("file:///C:/sensitive-file");

        assertNull(launchedCommand.get());
    }

    private LoginBrowserProperties enabledProperties() {
        LoginBrowserProperties properties = new LoginBrowserProperties();
        properties.setEnabled(true);
        properties.setCommand("browser.exe");
        return properties;
    }

    private static final class FakeProcess extends Process {

        private boolean alive = true;

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            alive = false;
            return 0;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            alive = false;
            return true;
        }

        @Override
        public int exitValue() {
            if (alive) {
                throw new IllegalThreadStateException("Process is still running");
            }
            return 0;
        }

        @Override
        public void destroy() {
            alive = false;
        }

        @Override
        public Process destroyForcibly() {
            alive = false;
            return this;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return Stream.empty();
        }
    }
}
