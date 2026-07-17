package com.example.ilinkbot;

import com.example.ilinkbot.deepseek.DeepSeekClient;
import com.example.ilinkbot.deepseek.DeepSeekConfig;
import com.example.ilinkbot.repository.ConversationRepository;
import com.example.ilinkbot.service.ChatService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public class IlinkBotApplication {

    private static final String NON_TEXT_REPLY = "你好，我是ClawBot";
    private static final String MODEL_ERROR_REPLY = "服务暂时不可用，请稍后重试";
    private static final String DEFAULT_DATABASE_URL = "jdbc:h2:file:./data/wechat-bot";

    public static void main(String[] args) throws Exception {
        DeepSeekConfig deepSeekConfig = DeepSeekConfig.fromEnvironment();
        ConversationRepository repository =
                new ConversationRepository(conversationDatabaseUrl());
        DeepSeekClient deepSeekClient = new DeepSeekClient(deepSeekConfig);
        ChatService chatService = new ChatService(repository, deepSeekClient, deepSeekConfig);

        ILinkConfig ilinkConfig =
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
                        .config(ilinkConfig)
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
                        .onMessage(new ConversationReplyListener(clientRef, chatService))
                        .build();
        clientRef.set(client);

        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(
                                () -> {
                                    client.close();
                                    deepSeekClient.close();
                                },
                                "ilink-shutdown"));

        String qrCodeContent = client.executeLogin();
        System.out.println("请扫码登录：");
        System.out.println(qrCodeContent);

        LoginContext context = client.getLoginFuture().get();
        System.out.println("机器人已启动，botId = " + context.getBotId());
        new CountDownLatch(1).await();
    }

    private static String conversationDatabaseUrl() throws IOException {
        String configured = System.getenv("CONVERSATION_DB_URL");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        Files.createDirectories(Path.of("data"));
        return DEFAULT_DATABASE_URL;
    }

    private static final class ConversationReplyListener implements OnMessageListener {
        private final AtomicReference<ILinkClient> clientRef;
        private final ChatService chatService;

        private ConversationReplyListener(
                AtomicReference<ILinkClient> clientRef, ChatService chatService) {
            this.clientRef = clientRef;
            this.chatService = chatService;
        }

        @Override
        public void onMessages(List<WeixinMessage> messages) {
            for (WeixinMessage message : messages) {
                if (!MessageReplyPolicy.shouldReply(message)) {
                    continue;
                }

                String userId = message.getFrom_user_id();
                Optional<String> text = MessageTextExtractor.extract(message);
                String reply = text.map(value -> modelReply(userId, value)).orElse(NON_TEXT_REPLY);
                sendReply(userId, reply);
            }
        }

        private String modelReply(String userId, String text) {
            try {
                return chatService.chat(userId, text);
            } catch (IOException | RuntimeException e) {
                System.err.println("DeepSeek 对话失败，userId=" + userId + ": " + e.getMessage());
                return MODEL_ERROR_REPLY;
            }
        }

        private void sendReply(String userId, String reply) {
            try {
                clientRef.get().sendText(userId, reply);
                System.out.println("已回复用户 " + userId);
            } catch (IOException | RuntimeException e) {
                System.err.println("回复用户失败 " + userId + ": " + e.getMessage());
            }
        }
    }
}
