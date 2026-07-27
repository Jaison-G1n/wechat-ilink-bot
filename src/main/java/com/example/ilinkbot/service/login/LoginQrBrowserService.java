package com.example.ilinkbot.service.login;

import com.example.ilinkbot.config.LoginBrowserProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class LoginQrBrowserService {

    private static final List<Path> WINDOWS_BROWSER_PATHS = List.of(
            Path.of("C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"),
            Path.of("C:/Program Files/Microsoft/Edge/Application/msedge.exe"),
            Path.of("C:/Program Files/Google/Chrome/Application/chrome.exe"),
            Path.of("C:/Program Files (x86)/Google/Chrome/Application/chrome.exe")
    );

    private final LoginBrowserProperties properties;
    private final BrowserProcessLauncher processLauncher;
    private final TemporaryDirectoryFactory temporaryDirectoryFactory;

    private boolean loginActive;
    private Process browserProcess;
    private Path browserProfileDirectory;

    @Autowired
    public LoginQrBrowserService(LoginBrowserProperties properties) {
        this(
                properties,
                command -> new ProcessBuilder(command)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start(),
                () -> Files.createTempDirectory("ilink-login-browser-")
        );
    }

    LoginQrBrowserService(
            LoginBrowserProperties properties,
            BrowserProcessLauncher processLauncher,
            TemporaryDirectoryFactory temporaryDirectoryFactory
    ) {
        this.properties = properties;
        this.processLauncher = processLauncher;
        this.temporaryDirectoryFactory = temporaryDirectoryFactory;
    }

    public static LoginQrBrowserService disabled() {
        LoginBrowserProperties properties = new LoginBrowserProperties();
        properties.setEnabled(false);
        return new LoginQrBrowserService(properties);
    }

    public synchronized void beginLogin() {
        closeBrowser("new-login");
        loginActive = true;
    }

    public synchronized void open(String qrCodeUrl) {
        if (!properties.isEnabled() || !loginActive) {
            return;
        }

        URI uri = parseQrCodeUri(qrCodeUrl);
        if (uri == null) {
            log.warn("QR login browser was not opened because the QR code URL is invalid");
            return;
        }

        String browserCommand = resolveBrowserCommand();
        if (!StringUtils.hasText(browserCommand)) {
            log.warn("QR login browser was not opened because Edge or Chrome was not found");
            return;
        }

        try {
            browserProfileDirectory = temporaryDirectoryFactory.create();
            List<String> command = new ArrayList<>();
            command.add(browserCommand);
            command.add("--user-data-dir=" + browserProfileDirectory.toAbsolutePath());
            command.add("--app=" + uri);
            command.add("--no-first-run");
            command.add("--no-default-browser-check");
            browserProcess = processLauncher.start(command);
            log.info("QR login browser opened browser={}", Path.of(browserCommand).getFileName());
        } catch (IOException | RuntimeException e) {
            log.warn("Failed to open QR login browser; use the QR code URL from the console", e);
            closeBrowser("browser-open-failed");
        }
    }

    public synchronized void completeLogin(String reason) {
        loginActive = false;
        closeBrowser(reason);
    }

    @PreDestroy
    void shutdown() {
        completeLogin("application-stop");
    }

    private URI parseQrCodeUri(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (scheme == null) {
                return null;
            }
            String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
            return normalizedScheme.equals("https") || normalizedScheme.equals("http") ? uri : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String resolveBrowserCommand() {
        if (StringUtils.hasText(properties.getCommand())) {
            return properties.getCommand().trim();
        }
        return WINDOWS_BROWSER_PATHS.stream()
                .filter(Files::isRegularFile)
                .map(Path::toString)
                .findFirst()
                .orElse("");
    }

    private void closeBrowser(String reason) {
        Process process = browserProcess;
        Path profileDirectory = browserProfileDirectory;
        browserProcess = null;
        browserProfileDirectory = null;

        if (process != null) {
            terminateProcessTree(process);
            log.info("QR login browser closed reason={}", reason);
        }
        deleteDirectory(profileDirectory);
    }

    private void terminateProcessTree(Process process) {
        List<ProcessHandle> descendants = process.descendants().toList();
        descendants.forEach(ProcessHandle::destroy);
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
        descendants.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
    }

    private void deleteDirectory(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(this::deletePath);
        } catch (IOException e) {
            log.debug("Failed to clean QR login browser profile directory={}", directory, e);
        }
    }

    private void deletePath(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            path.toFile().deleteOnExit();
        }
    }

    @FunctionalInterface
    interface BrowserProcessLauncher {
        Process start(List<String> command) throws IOException;
    }

    @FunctionalInterface
    interface TemporaryDirectoryFactory {
        Path create() throws IOException;
    }
}
