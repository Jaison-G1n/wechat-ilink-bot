package com.example.ilinkbot.service.blogger;

import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.repository.BotUserRepository;
import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.example.ilinkbot.service.wechat.WechatImageSendService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Base64;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 应用启动后检查小红书登录态：已登录则无需操作；未登录则把 MCP 生成的
 * 登录二维码推送到微信，并轮询登录结果，成功后通知用户。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class XiaohongshuLoginMonitor {

    private static final long MCP_WAIT_TIMEOUT_MS = 30_000L;
    private static final long LOGIN_WAIT_TIMEOUT_MS = 5 * 60_000L;
    private static final long WECHAT_LOGIN_WAIT_TIMEOUT_MS = 60_000L;
    private static final long POLL_INTERVAL_MS = 3_000L;

    private final XiaohongshuMcpProperties properties;
    private final XiaohongshuMcpClient mcpClient;
    private final BotUserRepository botUserRepository;
    private final WechatImageSendService wechatImageSendService;
    private final WechatInteractionService wechatInteractionService;
    private final ILinkClient iLinkClient;

    @EventListener(ApplicationReadyEvent.class)
    public void checkLoginOnStartup() {
        if (!properties.isLoginMonitorEnabled()) {
            return;
        }
        Thread worker = new Thread(this::runCheck, "xhs-login-monitor");
        worker.setDaemon(true);
        worker.start();
    }

    private void runCheck() {
        try {
            if (!waitForMcp()) {
                log.warn("xiaohongshu-mcp 未就绪，跳过小红书登录检查");
                return;
            }
            if (mcpClient.checkLoginStatus()) {
                log.info("小红书登录态正常，无需扫码");
                return;
            }
            XiaohongshuMcpClient.LoginQrcodeResult qr = mcpClient.getLoginQrcode();
            if (qr.loggedIn()) {
                log.info("小红书登录态正常（二维码接口确认）");
                return;
            }
            if (!StringUtils.hasText(qr.base64Image())) {
                log.warn("未获取到小红书登录二维码 base64，message={}", qr.message());
                return;
            }
            List<BotUserRecord> users = botUserRepository.findAll();
            if (users.isEmpty()) {
                log.warn("没有可推送的用户，跳过扫码通知");
                return;
            }
            if (!waitForWechatLogin()) {
                log.warn("等待微信登录超时（{}s），跳过小红书二维码推送，可重启应用重试",
                        WECHAT_LOGIN_WAIT_TIMEOUT_MS / 1000);
                return;
            }
            byte[] png = Base64.getDecoder().decode(qr.base64Image());
            GeneratedImage image = new GeneratedImage(
                    png, "png", "image/png", 0, 0, png.length, "xiaohongshu-qrcode");
            for (BotUserRecord user : users) {
                try {
                    if (StringUtils.hasText(qr.message())) {
                        wechatImageSendService.sendText(user.ilinkUserId(), qr.message());
                    }
                    wechatImageSendService.sendImage(user.ilinkUserId(), image);
                } catch (RuntimeException exception) {
                    log.warn("小红书登录二维码推送失败 userHash={} 原因={}",
                            mask(user.ilinkUserId()), exception.getMessage());
                }
            }
            log.info("小红书登录二维码已推送 userIdCount={}", users.size());
            pollUntilLoggedIn(users);
        } catch (RuntimeException exception) {
            log.warn("小红书登录检查失败 原因={}", exception.getMessage());
        }
    }

    private boolean waitForMcp() {
        long deadline = System.currentTimeMillis() + MCP_WAIT_TIMEOUT_MS;
        int port = properties.getProcessPort();
        while (System.currentTimeMillis() < deadline) {
            if (portListening(port)) {
                return true;
            }
            sleepQuietly(1_000L);
        }
        return portListening(port);
    }

    private boolean portListening(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 500);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    /** 推送二维码前等微信 bot 登录成功，避免 NotLoginException 导致推送失败。 */
    private boolean waitForWechatLogin() {
        long deadline = System.currentTimeMillis() + WECHAT_LOGIN_WAIT_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            try {
                if (iLinkClient.getLoginStatus() != null && iLinkClient.getLoginStatus().isLoggedIn()) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // 登录状态查询失败按未登录处理，继续等待
            }
            sleepQuietly(500L);
        }
        try {
            return iLinkClient.getLoginStatus() != null && iLinkClient.getLoginStatus().isLoggedIn();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private void pollUntilLoggedIn(List<BotUserRecord> users) {
        long deadline = System.currentTimeMillis() + LOGIN_WAIT_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            sleepQuietly(POLL_INTERVAL_MS);
            try {
                if (mcpClient.checkLoginStatus()) {
                    for (BotUserRecord user : users) {
                        try {
                            wechatInteractionService.sendText(
                                    user.ilinkUserId(), "✅ 小红书登录成功，可以正常使用小红书功能了。");
                        } catch (RuntimeException exception) {
                            log.warn("登录成功通知发送失败 userHash={}", mask(user.ilinkUserId()));
                        }
                    }
                    log.info("小红书扫码登录成功");
                    return;
                }
            } catch (RuntimeException ignored) {
                // MCP 忙碌或网络抖动，继续轮询
            }
        }
        log.warn("小红书登录等待超时（{}s），可稍后重新启动应用再扫码", LOGIN_WAIT_TIMEOUT_MS / 1000);
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private String mask(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        int length = value.length();
        if (length <= 4) {
            return "****";
        }
        return value.substring(0, 2) + "****" + value.substring(length - 2);
    }
}
