package com.example.ilinkbot.service.blogger;

import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 应用启动时按配置自动拉起 xiaohongshu-mcp，应用关闭时停掉自己启动的进程。
 * 端口已被占用（服务已在运行）时跳过，绝不重复启动第二个进程。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class XiaohongshuMcpProcessManager {

    private static final int PORT_PROBE_TIMEOUT_MS = 500;
    private static final long POLL_INTERVAL_MS = 1000L;

    private final XiaohongshuMcpProperties properties;

    private volatile Process process;

    @EventListener(ApplicationReadyEvent.class)
    public void startOnReady() {
        if (!properties.isProcessEnabled()) {
            return;
        }
        int port = properties.getProcessPort();
        if (portListening(port)) {
            log.info("xiaohongshu-mcp 端口 {} 已被占用，跳过自启动（可能已在运行）", port);
            return;
        }
        String path = properties.getProcessPath();
        if (!StringUtils.hasText(path)) {
            log.warn("未配置 xiaohongshu.mcp.process-path，无法自启动 xiaohongshu-mcp");
            return;
        }
        try {
            ProcessBuilder builder = buildProcess(path, port);
            builder.redirectErrorStream(true);
            Process started = builder.start();
            this.process = started;
            log.info("xiaohongshu-mcp 进程已启动 pid={} path={} port={} headless={}",
                    started.pid(), path, port, properties.isProcessHeadless());
            consumeOutput(started);
            if (waitForPort(port)) {
                log.info("xiaohongshu-mcp 就绪，端口 {} 已监听", port);
            } else {
                log.warn("xiaohongshu-mcp 启动超时（{}s），端口 {} 未监听", timeoutSeconds(), port);
            }
        } catch (IOException exception) {
            log.error("xiaohongshu-mcp 自启动失败 path={} 原因={}"
                    + "（若指向 Go 项目目录但系统没有 go 命令，请把 xiaohongshu.mcp.process-path 改为编译好的可执行文件，如 xxx-windows-amd64.exe）",
                    path, exception.getMessage());
        }
    }

    private ProcessBuilder buildProcess(String path, int port) throws IOException {
        // Go flag 的 bool 参数必须用等号形式：`-headless false` 会被解析成 true + 多余位置参数
        String headlessArg = "-headless=" + properties.isProcessHeadless();
        Path target = Path.of(path);
        if (Files.isDirectory(target)) {
            // Go 项目目录：go run .，-port 参数保证监听配置端口
            ProcessBuilder builder = new ProcessBuilder("go", "run", ".",
                    "-port", ":" + port, headlessArg);
            builder.directory(target.toFile());
            return builder;
        }
        ProcessBuilder builder = new ProcessBuilder(target.toAbsolutePath().toString(),
                "-port", ":" + port, headlessArg);
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            builder.directory(parent.toFile());
        }
        return builder;
    }

    private void consumeOutput(Process started) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log.debug("xiaohongshu-mcp: {}", line);
                }
            } catch (IOException ignored) {
                // 进程退出时流关闭属正常
            }
        }, "mcp-output");
        thread.setDaemon(true);
        thread.start();
    }

    private boolean waitForPort(int port) {
        long deadline = System.currentTimeMillis() + timeoutMillis();
        while (System.currentTimeMillis() < deadline) {
            if (portListening(port)) {
                return true;
            }
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return portListening(port);
            }
        }
        return portListening(port);
    }

    private boolean portListening(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), PORT_PROBE_TIMEOUT_MS);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    private long timeoutMillis() {
        return properties.getProcessStartupTimeout() == null
                ? 60_000L
                : Math.max(1_000L, properties.getProcessStartupTimeout().toMillis());
    }

    private long timeoutSeconds() {
        return timeoutMillis() / 1000L;
    }

    @PreDestroy
    public void stop() {
        Process current = process;
        if (current == null || !current.isAlive()) {
            return;
        }
        log.info("xiaohongshu-mcp 进程停止 pid={}", current.pid());
        current.destroy();
        try {
            if (!current.waitFor(5, TimeUnit.SECONDS)) {
                killTree(current.pid());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            killTree(current.pid());
        }
    }

    private void killTree(long pid) {
        String os = System.getProperty("os.name", "");
        if (os.toLowerCase().contains("win")) {
            try {
                new ProcessBuilder("taskkill", "/PID", String.valueOf(pid), "/T", "/F")
                        .inheritIO().start();
            } catch (IOException exception) {
                log.warn("taskkill 失败 pid={} 原因={}", pid, exception.getMessage());
            }
        } else {
            ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
        }
    }
}
