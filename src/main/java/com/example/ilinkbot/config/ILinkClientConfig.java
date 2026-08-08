package com.example.ilinkbot.config;

import com.example.ilinkbot.bot.WechatBotService;
import com.example.ilinkbot.service.login.LoginQrBrowserService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnDisconnectListener;
import com.github.wechat.ilink.sdk.core.listener.OnHeartbeatListener;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class ILinkClientConfig {

    @Bean(destroyMethod = "close")
    public ILinkClient iLinkClient(
            ObjectProvider<WechatBotService> wechatBotServiceProvider,
            LoginQrBrowserService loginQrBrowserService,
            @Value("${ilink.channel-version}") String channelVersion,
            @Value("${ilink.heartbeat-enabled}") boolean heartbeatEnabled,
            @Value("${ilink.heartbeat-interval-ms}") long heartbeatIntervalMs,
            @Value("${ilink.connect-timeout-ms}") long connectTimeoutMs,
            @Value("${ilink.read-timeout-ms}") long readTimeoutMs,
            @Value("${ilink.write-timeout-ms}") long writeTimeoutMs,
            @Value("${ilink.login-timeout-ms}") long loginTimeoutMs,
            @Value("${ilink.http-max-retries}") int httpMaxRetries,
            @Value("${ilink.retry-base-delay-ms}") long retryBaseDelayMs,
            @Value("${ilink.retry-max-delay-ms}") long retryMaxDelayMs,
            @Value("${ilink.retry-jitter-enabled}") boolean retryJitterEnabled,
            @Value("${ilink.auto-reconnect-enabled}") boolean autoReconnectEnabled,
            @Value("${ilink.reconnect-max-attempts}") int reconnectMaxAttempts,
            @Value("${ilink.reconnect-base-delay-ms}") long reconnectBaseDelayMs,
            @Value("${ilink.reconnect-max-delay-ms}") long reconnectMaxDelayMs) {

        ILinkConfig config = ILinkConfig.builder()
                .channelVersion(channelVersion)
                .connectTimeoutMs(connectTimeoutMs)
                .readTimeoutMs(readTimeoutMs)
                .writeTimeoutMs(writeTimeoutMs)
                .loginTimeoutMs(loginTimeoutMs)
                .httpMaxRetries(httpMaxRetries)
                .retryBaseDelayMs(retryBaseDelayMs)
                .retryMaxDelayMs(retryMaxDelayMs)
                .retryJitterEnabled(retryJitterEnabled)
                .heartbeatEnabled(heartbeatEnabled)
                .heartbeatIntervalMs(heartbeatIntervalMs)
                .autoReconnectEnabled(autoReconnectEnabled)
                .reconnectMaxAttempts(reconnectMaxAttempts)
                .reconnectBaseDelayMs(reconnectBaseDelayMs)
                .reconnectMaxDelayMs(reconnectMaxDelayMs)
                .build();

        return ILinkClient.builder()
                .config(config)
                .onLogin(new OnLoginListener() {
                    @Override
                    public void onLoginSuccess(LoginContext context) {
                        loginQrBrowserService.completeLogin("login-success");
                        log.info("登录成功 botId={}", context.getBotId());
                    }

                    @Override
                    public void onLoginFailure(Throwable throwable) {
                        wechatBotServiceProvider.getObject().markLoginFailed();
                        loginQrBrowserService.completeLogin("login-failure-or-expired");
                        log.error("登录失败", throwable);
                    }
                })
                .onMessage(messages -> wechatBotServiceProvider.getObject().handleMessages(messages))
                .onHeartbeat(new OnHeartbeatListener() {
                    @Override
                    public void onHeartbeatSuccess() {
                        // 心跳成功是高频事件，默认不打印日志，避免刷屏。
                    }

                    @Override
                    public void onHeartbeatFailure(Throwable throwable) {
                        // 心跳失败是高频事件，默认不打印日志，避免刷屏。
                    }
                })
                .onDisconnect(new OnDisconnectListener() {
                    @Override
                    public void onDisconnect(Throwable throwable) {
                        log.error("微信 iLink 连接断开", throwable);
                    }

                    @Override
                    public void onReconnectStart(int attempt) {
                        log.info("微信 iLink 开始重连 attempt={}", attempt);
                    }

                    @Override
                    public void onReconnectSuccess() {
                        log.info("微信 iLink 重连成功");
                    }

                    @Override
                    public void onReconnectFailed(Throwable throwable) {
                        log.error("微信 iLink 重连失败", throwable);
                    }
                })
                .build();
    }
}
