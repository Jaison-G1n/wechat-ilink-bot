package com.example.ilinkbot;

import com.example.ilinkbot.deepseek.DeepSeekClient;
import com.example.ilinkbot.deepseek.DeepSeekConfig;
import com.example.ilinkbot.multimodal.BailianConfig;
import com.example.ilinkbot.multimodal.GeneratedImage;
import com.example.ilinkbot.multimodal.ImageGenerationClient;
import com.example.ilinkbot.multimodal.ImageIntent;
import com.example.ilinkbot.multimodal.ImageIntentClassifier;
import com.example.ilinkbot.multimodal.ImageValidator;
import com.example.ilinkbot.multimodal.MediaStorage;
import com.example.ilinkbot.multimodal.StoredImage;
import com.example.ilinkbot.multimodal.ValidatedImage;
import com.example.ilinkbot.multimodal.VisionModelClient;
import com.example.ilinkbot.repository.ConversationRepository;
import com.example.ilinkbot.repository.MediaAssetRepository;
import com.example.ilinkbot.service.ChatService;
import com.example.ilinkbot.service.SystemPromptRegistry;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public class IlinkBotApplication {

    private static final String NON_IMAGE_MEDIA_REPLY = "你好，我是ClawBot";
    private static final String MODEL_ERROR_REPLY = "服务暂时不可用，请稍后重试";
    private static final String IMAGE_ERROR_REPLY = "图片处理失败，请稍后重试";
    private static final String DEFAULT_DATABASE_URL = "jdbc:h2:file:./data/wechat-bot";

    public static void main(String[] args) throws Exception {
        DeepSeekConfig deepSeekConfig = DeepSeekConfig.fromEnvironment();
        BailianConfig bailianConfig = BailianConfig.fromEnvironment();
        String databaseUrl = conversationDatabaseUrl();
        ConversationRepository conversationRepository = new ConversationRepository(databaseUrl);
        MediaAssetRepository mediaAssetRepository = new MediaAssetRepository(databaseUrl);
        DeepSeekClient deepSeekClient = new DeepSeekClient(deepSeekConfig);
        ChatService chatService =
                new ChatService(conversationRepository, deepSeekClient, deepSeekConfig);
        ImageValidator imageValidator = new ImageValidator();
        VisionModelClient visionClient = new VisionModelClient(bailianConfig);
        ImageGenerationClient imageGenerationClient =
                new ImageGenerationClient(bailianConfig, imageValidator);
        ImageIntentClassifier imageIntentClassifier = new ImageIntentClassifier(deepSeekClient);
        SystemPromptRegistry systemPromptRegistry = new SystemPromptRegistry(deepSeekConfig);
        MediaStorage mediaStorage = new MediaStorage(Path.of("data", "media"));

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
                        .onLogin(loginListener())
                        .onMessage(
                                new MultimodalReplyListener(
                                        clientRef,
                                        chatService,
                                        imageIntentClassifier,
                                        imageValidator,
                                        visionClient,
                                        imageGenerationClient,
                                        mediaStorage,
                                        mediaAssetRepository,
                                        bailianConfig,
                                        systemPromptRegistry))
                        .build();
        clientRef.set(client);

        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(
                                () -> {
                                    client.close();
                                    deepSeekClient.close();
                                    visionClient.close();
                                    imageGenerationClient.close();
                                },
                                "ilink-shutdown"));

        String qrCodeContent = client.executeLogin();
        System.out.println("请扫码登录：");
        System.out.println(qrCodeContent);
        LoginContext context = client.getLoginFuture().get();
        System.out.println("机器人已启动，botId = " + context.getBotId());
        new CountDownLatch(1).await();
    }

    private static OnLoginListener loginListener() {
        return new OnLoginListener() {
            @Override
            public void onLoginSuccess(LoginContext context) {
                System.out.println("登录成功，userId = " + context.getUserId());
            }

            @Override
            public void onLoginFailure(Throwable throwable) {
                System.err.println("登录失败: " + throwable.getMessage());
            }
        };
    }

    private static String conversationDatabaseUrl() throws IOException {
        String configured = System.getenv("CONVERSATION_DB_URL");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        Files.createDirectories(Path.of("data"));
        return DEFAULT_DATABASE_URL;
    }

    private static final class MultimodalReplyListener implements OnMessageListener {
        private final AtomicReference<ILinkClient> clientRef;
        private final ChatService chatService;
        private final ImageIntentClassifier intentClassifier;
        private final ImageValidator imageValidator;
        private final VisionModelClient visionClient;
        private final ImageGenerationClient imageGenerationClient;
        private final MediaStorage mediaStorage;
        private final MediaAssetRepository mediaAssetRepository;
        private final BailianConfig bailianConfig;
        private final SystemPromptRegistry systemPromptRegistry;

        private MultimodalReplyListener(
                AtomicReference<ILinkClient> clientRef,
                ChatService chatService,
                ImageIntentClassifier intentClassifier,
                ImageValidator imageValidator,
                VisionModelClient visionClient,
                ImageGenerationClient imageGenerationClient,
                MediaStorage mediaStorage,
                MediaAssetRepository mediaAssetRepository,
                BailianConfig bailianConfig,
                SystemPromptRegistry systemPromptRegistry) {
            this.clientRef = clientRef;
            this.chatService = chatService;
            this.intentClassifier = intentClassifier;
            this.imageValidator = imageValidator;
            this.visionClient = visionClient;
            this.imageGenerationClient = imageGenerationClient;
            this.mediaStorage = mediaStorage;
            this.mediaAssetRepository = mediaAssetRepository;
            this.bailianConfig = bailianConfig;
            this.systemPromptRegistry = systemPromptRegistry;
        }

        @Override
        public void onMessages(List<WeixinMessage> messages) {
            for (WeixinMessage message : messages) {
                if (!MessageReplyPolicy.shouldReply(message)) {
                    continue;
                }
                String userId = message.getFrom_user_id();
                Optional<String> text = MessageTextExtractor.extract(message);
                Optional<MessageItem> imageItem = MessageImageExtractor.extract(message);
                if (imageItem.isPresent()) {
                    handleIncomingImage(userId, text.orElse(null), imageItem.get());
                } else if (text.isPresent()) {
                    handleText(userId, text.get());
                } else {
                    sendText(userId, NON_IMAGE_MEDIA_REPLY);
                }
            }
        }

        private void handleIncomingImage(String userId, String userText, MessageItem item) {
            try {
                ImageIntent intent = intentClassifier.classifyImage(userText);
                byte[] bytes = clientRef.get().downloadImageFromMessageItem(item);
                ValidatedImage image =
                        imageValidator.validate(bytes, bailianConfig.maxInputImageBytes());
                String description = visionClient.describe(image, userText, intent.intent());
                String normalizedMessage = imageContext(description, userText);
                sendText(
                        userId,
                        chatService.chat(
                                userId,
                                normalizedMessage,
                                systemPromptRegistry.promptFor(intent.intent())));
            } catch (IOException | RuntimeException e) {
                System.err.println("图片理解失败，userId=" + userId + ": " + e.getMessage());
                sendText(userId, IMAGE_ERROR_REPLY);
            }
        }

        private void handleText(String userId, String text) {
            ImageIntent intent;
            try {
                intent =
                        intentClassifier.classify(
                                text, mediaAssetRepository.findLatestGenerated(userId));
            } catch (IOException e) {
                intent = ImageIntent.chat();
            }
            if (!intent.generateImage()) {
                sendText(userId, modelReply(userId, text, intent.intent()));
                return;
            }
            if (!intent.generationAllowed()) {
                sendText(userId, intent.userNotice());
                return;
            }

            try {
                if (intent.userNotice() != null && !intent.userNotice().isBlank()) {
                    sendText(userId, intent.userNotice());
                }
                GeneratedImage generated =
                        imageGenerationClient.generate(intent.prompt(), intent.aspectRatio());
                StoredImage stored = mediaStorage.saveGenerated(generated);
                mediaAssetRepository.saveGenerated(userId, stored);
                clientRef.get()
                        .sendImage(
                                userId,
                                generated.image().bytes(),
                                stored.fileName(),
                                null);
                chatService.recordExchange(
                        userId,
                        text,
                        "[已生成图片 " + intent.aspectRatio().ratio() + "] " + intent.prompt());
                System.out.println("已生成并回复图片，userId=" + userId + ", mediaId=" + stored.id());
            } catch (IOException | RuntimeException e) {
                System.err.println("图片生成失败，userId=" + userId + ": " + e.getMessage());
                sendText(userId, IMAGE_ERROR_REPLY);
            }
        }

        private String modelReply(String userId, String text, com.example.ilinkbot.multimodal.BotIntent intent) {
            try {
                return chatService.chat(userId, text, systemPromptRegistry.promptFor(intent));
            } catch (IOException | RuntimeException e) {
                System.err.println("DeepSeek 对话失败，userId=" + userId + ": " + e.getMessage());
                return MODEL_ERROR_REPLY;
            }
        }

        private void sendText(String userId, String reply) {
            try {
                clientRef.get().sendText(userId, reply);
            } catch (IOException | RuntimeException e) {
                System.err.println("回复用户失败 " + userId + ": " + e.getMessage());
            }
        }

        private static String imageContext(String description, String userText) {
            StringBuilder context = new StringBuilder("用户发送了一张图片。\n视觉识别结果：").append(description);
            if (userText != null && !userText.isBlank()) {
                context.append("\n用户随图片发送的文字：").append(userText.trim());
            }
            return context.toString();
        }
    }
}
