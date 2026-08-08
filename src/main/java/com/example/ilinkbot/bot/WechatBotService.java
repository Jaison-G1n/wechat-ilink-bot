package com.example.ilinkbot.bot;

import com.example.ilinkbot.exception.BotException;
import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.config.WechatInteractionProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.handler.AudioMessageHandler;
import com.example.ilinkbot.handler.FileMessageHandler;
import com.example.ilinkbot.handler.ImageMessageHandler;
import com.example.ilinkbot.bot.message.Message;
import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.login.LoginQrBrowserService;
import com.example.ilinkbot.service.weekly.WeeklyProgressNotificationService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.exception.ILinkException;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.TextItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class WechatBotService {

    private static final long LOGIN_RETRY_INTERVAL_SECONDS = 30;

    private final ILinkClient client;

    private final ImageMessageHandler imageMessageHandler;

    private final AudioMessageHandler audioMessageHandler;

    private final FileMessageHandler fileMessageHandler;

    private final TextMessageRouter textMessageRouter;

    private final WechatInteractionService wechatInteractionService;

    private final LoginQrBrowserService loginQrBrowserService;

    private final WeeklyProgressNotificationService weeklyProgressNotificationService;

    @Value("${ilink.auto-start:true}")
    private boolean autoStart;

    private final ScheduledExecutorService loginRetryExecutor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "wechat-login-retry");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean loginQrObtained;

    @Autowired
    public WechatBotService(
            ILinkClient client,
            ImageMessageHandler imageMessageHandler,
            AudioMessageHandler audioMessageHandler,
            FileMessageHandler fileMessageHandler,
            TextMessageRouter textMessageRouter,
            WechatInteractionService wechatInteractionService,
            LoginQrBrowserService loginQrBrowserService,
            WeeklyProgressNotificationService weeklyProgressNotificationService
    ) {
        this.client = client;
        this.imageMessageHandler = imageMessageHandler;
        this.audioMessageHandler = audioMessageHandler;
        this.fileMessageHandler = fileMessageHandler;
        this.textMessageRouter = textMessageRouter;
        this.wechatInteractionService = wechatInteractionService;
        this.loginQrBrowserService = loginQrBrowserService;
        this.weeklyProgressNotificationService = weeklyProgressNotificationService;
    }

    /** Preserves the constructor used by focused tests that do not need notification recovery. */
    public WechatBotService(
            ILinkClient client,
            ImageMessageHandler imageMessageHandler,
            AudioMessageHandler audioMessageHandler,
            FileMessageHandler fileMessageHandler,
            TextMessageRouter textMessageRouter,
            WechatInteractionService wechatInteractionService,
            LoginQrBrowserService loginQrBrowserService
    ) {
        this(client, imageMessageHandler, audioMessageHandler, fileMessageHandler, textMessageRouter,
                wechatInteractionService, loginQrBrowserService, null);
    }

    public WechatBotService(
            ILinkClient client,
            ImageMessageHandler imageMessageHandler,
            AudioMessageHandler audioMessageHandler,
            FileMessageHandler fileMessageHandler,
            TextMessageRouter textMessageRouter,
            ChatMessagePersistenceService chatMessagePersistenceService
    ) {
        this(
                client,
                imageMessageHandler,
                audioMessageHandler,
                fileMessageHandler,
                textMessageRouter,
                new WechatInteractionService(client, chatMessagePersistenceService, new WechatInteractionProperties()),
                LoginQrBrowserService.disabled(),
                null
        );
    }

    @PostConstruct
    public void start() {
        if (!autoStart) {
            log.info("Wechat bot auto start is disabled");
            return;
        }
        // 登录失败不再让整个应用退出：网络/DNS 瞬时故障时自动重试，避免一次抖动干掉机器人。
        // 调度器全程保持运行：拿到二维码后每次 tick 只是空返回；登录中途失败时由
        // markLoginFailed() 复位 loginQrObtained，下个 tick 会自动重新发起登录。
        loginRetryExecutor.scheduleWithFixedDelay(
                this::tryLogin, 0, LOGIN_RETRY_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void tryLogin() {
        if (loginQrObtained) {
            return;
        }
        try {
            log.info("Wechat bot starting");
            loginQrBrowserService.beginLogin();
            String qrCode = client.executeLogin();
            if (loginQrObtained) {
                return;
            }
            loginQrBrowserService.open(qrCode);
            log.info("Please scan WeChat login QR code\n{}", qrCode);
            loginQrObtained = true;
        } catch (ILinkException e) {
            loginQrBrowserService.completeLogin("login-start-failed");
            log.error("iLink 登录失败，{} 秒后自动重试", LOGIN_RETRY_INTERVAL_SECONDS, e);
        } catch (RuntimeException e) {
            loginQrBrowserService.completeLogin("login-start-failed");
            log.error("微信登录启动失败，{} 秒后自动重试", LOGIN_RETRY_INTERVAL_SECONDS, e);
        }
    }

    /**
     * 由 ILinkClient 的 onLoginFailure 回调调用：SDK 登录轮询失败（如 get_qrcode_status 超时）后，
     * 复位二维码状态，让 30 秒重试调度在下个周期自动重新发起登录，而不是一直等到手动重启。
     */
    public void markLoginFailed() {
        loginQrObtained = false;
    }

    public void handleMessages(List<WeixinMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }

        messages.forEach(message -> {
            try {
                handleIncomingMessage(message);
            } catch (Exception exception) {
                // 单条消息失败绝不能中断 iLink 轮询循环，否则机器人会“一直不回复”。
                log.error("单条消息处理失败，已跳过以避免消息轮询中断", exception);
            } finally {
                flushPendingWeeklyNotification(message == null ? null : message.getFrom_user_id());
            }
        });
    }

    /** Uses the context refreshed by this inbound message to deliver the latest queued task state. */
    private void flushPendingWeeklyNotification(String userId) {
        if (weeklyProgressNotificationService == null || !StringUtils.hasText(userId)) return;
        try {
            weeklyProgressNotificationService.flushPending(userId);
        } catch (RuntimeException exception) {
            log.warn("流程=周计划 步骤=触发补发通知失败 userHash={} exceptionType={}",
                    Integer.toHexString(userId.hashCode()), exception.getClass().getSimpleName());
        }
    }

    public void sendMessage(String userId, String text) {
        wechatInteractionService.sendText(userId, text);
    }

    private void handleIncomingMessage(WeixinMessage weixinMessage) {
        String userId = weixinMessage.getFrom_user_id();
        List<MessageItem> items = weixinMessage.getItem_list();
        if (!StringUtils.hasText(userId) || items == null || items.isEmpty()) {
            return;
        }

        Optional<MessageItem> imageItem = findFirstImageItem(items);
        if (imageItem.isPresent()) {
            String platformMessageId = externalMessageId(weixinMessage);
            String turnId = UUID.randomUUID().toString();
            Long inboundId = null;
            try {
                var saved = wechatInteractionService.saveInboundIfAbsent(userId, platformMessageId, turnId, ChatMessageType.IMAGE, null);
                if (saved.isEmpty()) {
                    log.info("Ignored duplicate inbound image duplicateMessage=true user={}", Integer.toHexString(userId.hashCode()));
                    return;
                }
                inboundId = saved.get().id();
            } catch (RuntimeException e) {
                log.warn("Inbound image persistence unavailable persistenceUnavailable=true dedupUnavailable=true user={}", Integer.toHexString(userId.hashCode()));
            }
            var context = new InboundMessageContext(userId, platformMessageId, inboundId, turnId, weixinMessage.getContext_token());
            String explicitImageInstruction = extractTextContent(items);
            wechatInteractionService.sendProcessingNotice(userId, ProcessingKind.IMAGE_UNDERSTANDING);
            String reply = wechatInteractionService.withTyping(
                    userId,
                    () -> imageMessageHandler.handle(context, imageItem.get(), explicitImageInstruction)
            );
            sendImageReply(userId, reply);
            return;
        }

        Optional<MessageItem> voiceItem = findFirstVoiceItem(items);
        if (voiceItem.isPresent()) {
            String reply = wechatInteractionService.withTyping(
                    userId,
                    () -> audioMessageHandler.handle(userId, voiceItem.get(), weixinMessage.getContext_token(), externalMessageId(weixinMessage))
            );
            if (StringUtils.hasText(reply)) {
                sendMessage(userId, reply);
            }
            return;
        }

        Optional<MessageItem> fileItem = findFirstFileItem(items);
        if (fileItem.isPresent()) {
            String reply = wechatInteractionService.withTyping(
                    userId,
                    () -> fileMessageHandler.handle(userId, fileItem.get(), weixinMessage.getContext_token(), externalMessageId(weixinMessage))
            );
            if (StringUtils.hasText(reply)) {
                sendMessage(userId, reply);
            }
            return;
        }

        Message message = toMessage(weixinMessage, items);
        if (!StringUtils.hasText(message.getUserId()) || !StringUtils.hasText(message.getContent())) {
            log.info("Received unsupported message type userId={}", message.getUserId());
            return;
        }

        log.info("Received text message textLength={}", message.getContent().length());
        String platformMessageId = externalMessageId(weixinMessage);
        if (wechatInteractionService.saveInboundIfAbsent(message.getUserId(), platformMessageId, UUID.randomUUID().toString(), ChatMessageType.TEXT, message.getContent()).isEmpty()) {
            log.info("Ignored duplicate inbound text message");
            return;
        }
        TextRouteResult result = wechatInteractionService.withTyping(
                message.getUserId(),
                () -> textMessageRouter.route(
                        message.getUserId(),
                        message.getContent(),
                        weixinMessage.getContext_token(),
                        externalMessageId(weixinMessage)
                )
        );
        if (result.handled() && StringUtils.hasText(result.reply())) {
            sendMessage(message.getUserId(), result.reply());
        }
    }

    private void sendImageReply(String userId, String text) {
        wechatInteractionService.sendText(userId, text);
        log.info("Image text reply sent userId={}", userId);
    }

    private String externalMessageId(WeixinMessage message) {
        return message.getMessage_id() == null ? null : String.valueOf(message.getMessage_id());
    }

    private Message toMessage(WeixinMessage weixinMessage, List<MessageItem> items) {
        Message message = new Message();
        message.setUserId(weixinMessage.getFrom_user_id());
        message.setContent(extractTextContent(items));
        return message;
    }

    private String extractTextContent(List<MessageItem> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .map(MessageItem::getText_item)
                .filter(Objects::nonNull)
                .map(TextItem::getText)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("\n"));
    }

    private Optional<MessageItem> findFirstImageItem(List<MessageItem> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.getImage_item() != null)
                .findFirst();
    }

    private Optional<MessageItem> findFirstVoiceItem(List<MessageItem> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.getVoice_item() != null)
                .findFirst();
    }

    private Optional<MessageItem> findFirstFileItem(List<MessageItem> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.getFile_item() != null)
                .findFirst();
    }
}
