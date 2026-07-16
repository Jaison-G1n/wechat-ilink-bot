package com.example.ilinkbot;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public class IlinkBotApplication {

    private static final String FIXED_REPLY = "你好，我是ClawBot";

    public static void main(String[] args) throws Exception {
        ILinkConfig config =
                ILinkConfig.builder()
                        .connectTimeoutMs(35000)
                        .readTimeoutMs(35000)
                        .writeTimeoutMs(35000)
                        .httpMaxRetries(3)
                        .retryBaseDelayMs(1000)
                        .retryMaxDelayMs(10000)
                        .heartbeatEnabled(true)
                        .heartbeatIntervalMs(30000)
                        .channelVersion("1.0.0")
                        .build();

        AtomicReference<ILinkClient> clientRef = new AtomicReference<>();
        ILinkClient client =
                ILinkClient.builder()
                        .config(config)
                        .onLogin(
                                new OnLoginListener() {
                                    @Override
                                    public void onLoginSuccess(LoginContext context) {
                                        System.out.println("登录成功，userId = " + context.getUserId());
                                    }

                                    @Override
                                    public void onLoginFailure(Throwable throwable) {
                                        System.err.println("登录失败: " + throwable.getMessage());
                                    }
                                })
                        .onMessage(new FixedReplyListener(clientRef))
                        .build();
        clientRef.set(client);

        Runtime.getRuntime().addShutdownHook(new Thread(client::close, "ilink-shutdown"));

        String qrCodeContent = client.executeLogin();
        System.out.println("请扫码登录：");
        System.out.println(qrCodeContent);

        LoginContext context = client.getLoginFuture().get();
        System.out.println("机器人已启动，botId = " + context.getBotId());
        new CountDownLatch(1).await();
    }

    private static final class FixedReplyListener implements OnMessageListener {
        private final AtomicReference<ILinkClient> clientRef;

        private FixedReplyListener(AtomicReference<ILinkClient> clientRef) {
            this.clientRef = clientRef;
        }

        @Override
        public void onMessages(List<WeixinMessage> messages) {
            for (WeixinMessage message : messages) {
                if (!MessageReplyPolicy.shouldReply(message)) {
                    continue;
                }

                try {
                    clientRef.get().sendText(message.getFrom_user_id(), FIXED_REPLY);
                    System.out.println("已回复用户 " + message.getFrom_user_id());
                } catch (IOException | RuntimeException e) {
                    System.err.println(
                            "回复用户失败 " + message.getFrom_user_id() + ": " + e.getMessage());
                }
            }
        }
    }
}
