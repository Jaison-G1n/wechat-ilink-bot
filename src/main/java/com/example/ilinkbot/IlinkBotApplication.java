package com.example.ilinkbot;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public class IlinkBotApplication {

    // 收到文本消息后发送给微信用户的固定回复。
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

        // 消息监听器在客户端创建完成后需要调用 sendText，因此使用引用延后注入客户端。
        AtomicReference<ILinkClient> clientRef = new AtomicReference<ILinkClient>();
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
                        // 注册自动回复监听器，心跳轮询拉到新消息后会调用它。
                        .onMessage(new FixedReplyListener(clientRef))
                        .build();
        clientRef.set(client);

        // 通过 Ctrl+C 等方式退出程序时，释放轮询线程和网络资源。
        Runtime.getRuntime().addShutdownHook(new Thread(client::close, "ilink-shutdown"));

        String qrCodeContent = client.executeLogin();
        System.out.println("请扫码登录：");
        System.out.println(qrCodeContent);

        LoginContext context = client.getLoginFuture().get();
        System.out.println("机器人已启动，botId = " + context.getBotId());

        // 保持主线程运行，否则 main 方法结束后客户端会停止接收微信消息。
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
                // 当前机器人只回复文本消息，并忽略没有发送者 ID 的无效消息。
                if (!containsText(message) || message.getFrom_user_id() == null) {
                    continue;
                }

                try {
                    // contextToken 已在拉取消息时缓存，可以直接回复本条消息的发送者。
                    clientRef.get().sendText(message.getFrom_user_id(), FIXED_REPLY);
                    System.out.println("已回复用户: " + message.getFrom_user_id());
                } catch (IOException | RuntimeException e) {
                    // 单条消息回复失败时仅记录错误，避免影响后续消息的接收和回复。
                    System.err.println(
                            "回复用户失败 " + message.getFrom_user_id() + ": " + e.getMessage());
                }
            }
        }

        private boolean containsText(WeixinMessage message) {
            if (message.getItem_list() == null) {
                return false;
            }
            for (MessageItem item : message.getItem_list()) {
                if (item != null && item.getText_item() != null) {
                    return true;
                }
            }
            return false;
        }
    }
}
