package com.example.ilinkbot.handler;

import com.example.ilinkbot.client.AudioModelClient;
import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.audio.AudioAnalysisResult;
import com.example.ilinkbot.model.audio.AudioDownloadResult;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.audio.AudioMessageService;
import com.example.ilinkbot.service.voice.NativeVoiceEchoTestService;
import com.example.ilinkbot.service.wechat.WechatImageSendService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
public class AudioMessageHandler {

    private static final String AUDIO_DISABLED_REPLY = "\u8bed\u97f3\u529f\u80fd\u6682\u65f6\u6ca1\u6709\u5f00\u542f\u3002";
    private static final String PENDING_ACCEPTED_REPLY = "\u597d\u5462\uff0c\u4e0b\u4e00\u6bb5\u8bed\u97f3\u53d1\u6765\u540e\u6211\u4f1a\u5e2e\u4f60\u8ba4\u771f\u542c\u4e00\u542c\u3002";
    private static final String BUSY_REPLY = "\u73b0\u5728\u8bed\u97f3\u4efb\u52a1\u6709\u70b9\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";
    private static final String DOWNLOAD_FAILED_REPLY = "\u8fd9\u6bb5\u8bed\u97f3\u6682\u65f6\u6ca1\u6709\u4e0b\u8f7d\u6210\u529f\uff0c\u53ef\u4ee5\u7a0d\u540e\u91cd\u65b0\u53d1\u4e00\u6b21\u5462\u3002";
    private static final String ANALYSIS_FAILED_REPLY = "\u8fd9\u6bb5\u8bed\u97f3\u6682\u65f6\u6ca1\u6709\u5206\u6790\u6210\u529f\uff0c\u53ef\u4ee5\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u5462\u3002";
    private static final String ECHO_FAILED_REPLY = "\u539f\u59cb\u8bed\u97f3\u56de\u4f20\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u65b0\u53d1\u9001\u201c\u6d4b\u8bd5\u8bed\u97f3\u6c14\u6ce1\u201d\u3002";
    private static final String DEFAULT_ANALYSIS_INSTRUCTION = "\u8bf7\u5206\u6790\u8fd9\u6bb5\u8bed\u97f3";
    private static final String AUDIO_UNDERSTANDING_NOTICE = "\u6b63\u5728\u542c\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002";

    private final AudioProperties properties;

    private final AudioIntentDetector audioIntentDetector;

    private final AudioMessageService audioMessageService;

    private final AudioModelClient audioModelClient;

    private final WechatImageSendService outboundService;

    private final TextMessageRouter textMessageRouter;

    private final NativeVoiceEchoTestService nativeVoiceEchoTestService;

    private final WechatInteractionService wechatInteractionService;

    private final ThreadPoolTaskExecutor executor;

    @Autowired
    public AudioMessageHandler(
            AudioProperties properties,
            AudioIntentDetector audioIntentDetector,
            AudioMessageService audioMessageService,
            AudioModelClient audioModelClient,
            WechatImageSendService outboundService,
            TextMessageRouter textMessageRouter,
            NativeVoiceEchoTestService nativeVoiceEchoTestService,
            WechatInteractionService wechatInteractionService,
            @Qualifier("audioProcessingExecutor") ThreadPoolTaskExecutor executor
    ) {
        this.properties = properties;
        this.audioIntentDetector = audioIntentDetector;
        this.audioMessageService = audioMessageService;
        this.audioModelClient = audioModelClient;
        this.outboundService = outboundService;
        this.textMessageRouter = textMessageRouter;
        this.nativeVoiceEchoTestService = nativeVoiceEchoTestService;
        this.wechatInteractionService = wechatInteractionService;
        this.executor = executor;
    }

    public AudioMessageHandler(
            AudioProperties properties,
            AudioIntentDetector audioIntentDetector,
            AudioMessageService audioMessageService,
            AudioModelClient audioModelClient,
            WechatImageSendService outboundService,
            TextMessageRouter textMessageRouter,
            NativeVoiceEchoTestService nativeVoiceEchoTestService,
            ThreadPoolTaskExecutor executor
    ) {
        this(properties, audioIntentDetector, audioMessageService, audioModelClient, outboundService, textMessageRouter, nativeVoiceEchoTestService, null, executor);
    }

    public String handle(String userId, MessageItem item) {
        return handle(userId, item, null, null);
    }

    public String handle(String userId, MessageItem item, String contextToken, String inboundMessageId) {
        if (!properties.isEnabled()) {
            return AUDIO_DISABLED_REPLY;
        }
        if (item == null || item.getVoice_item() == null) {
            return "";
        }

        if (nativeVoiceEchoTestService.hasActive(userId)) {
            try {
                nativeVoiceEchoTestService.echoOriginalVoice(userId, item, contextToken, inboundMessageId);
            } catch (RuntimeException e) {
                log.error("Native voice echo test failed userId={}", userId, e);
                return ECHO_FAILED_REPLY;
            }
            return "";
        }

        VoiceItem voiceItem = item.getVoice_item();
        String transcript = voiceItem.getText();
        if (audioIntentDetector.registerPendingIfNeeded(userId, transcript)) {
            log.info("Pending audio instruction registered userId={} textLength={}", userId, transcript.length());
            return PENDING_ACCEPTED_REPLY;
        }

        if (!audioIntentDetector.shouldAnalyzeRawAudio(userId, transcript) && StringUtils.hasText(transcript)) {
            TextRouteResult result = textMessageRouter.route(userId, transcript);
            return result.reply();
        }

        Optional<String> pendingInstruction = audioIntentDetector.consumePendingInstruction(userId);
        String instruction = pendingInstruction.orElse(StringUtils.hasText(transcript) ? transcript : DEFAULT_ANALYSIS_INSTRUCTION);
        try {
            executor.execute(() -> analyzeAndReply(userId, item, instruction));
            log.info("Audio analysis task submitted userId={} queueSize={}", userId, queueSize());
            return processingNotice(ProcessingKind.AUDIO_UNDERSTANDING);
        } catch (RejectedExecutionException e) {
            log.warn("Audio task queue is full userId={}", userId);
            return BUSY_REPLY;
        }
    }

    private void analyzeAndReply(String userId, MessageItem item, String instruction) {
        startTyping(userId);
        try {
            AudioDownloadResult downloadResult = audioMessageService.download(userId, item);
            if (!downloadResult.success()) {
                outboundService.sendText(userId, DOWNLOAD_FAILED_REPLY);
                return;
            }

            AudioAnalysisResult analysisResult = audioModelClient.analyze(downloadResult.payload(), instruction, properties);
            if (!analysisResult.success() || !StringUtils.hasText(analysisResult.content())) {
                outboundService.sendText(userId, audioFailureReply(analysisResult));
                return;
            }

            outboundService.sendText(userId, analysisResult.content());
        } finally {
            stopTyping(userId);
        }
    }

    private String audioFailureReply(AudioAnalysisResult result) {
        if (result != null && "MODEL_RATE_LIMITED".equals(result.errorCode())) {
            return "\u8bed\u97f3\u5206\u6790\u8bf7\u6c42\u6709\u70b9\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";
        }
        if (result != null && "MODEL_TIMEOUT".equals(result.errorCode())) {
            return "\u8fd9\u6bb5\u8bed\u97f3\u5206\u6790\u5f97\u6709\u70b9\u4e45\uff0c\u521a\u624d\u6ca1\u6709\u6210\u529f\uff0c\u53ef\u4ee5\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";
        }
        return ANALYSIS_FAILED_REPLY;
    }

    private int queueSize() {
        if (executor.getThreadPoolExecutor() == null) {
            return 0;
        }
        return executor.getThreadPoolExecutor().getQueue().size();
    }

    private String processingNotice(ProcessingKind kind) {
        if (wechatInteractionService == null) {
            return AUDIO_UNDERSTANDING_NOTICE;
        }
        return wechatInteractionService.processingNotice(kind);
    }

    private void startTyping(String userId) {
        if (wechatInteractionService != null) {
            wechatInteractionService.startTyping(userId);
        }
    }

    private void stopTyping(String userId) {
        if (wechatInteractionService != null) {
            wechatInteractionService.stopTyping(userId);
        }
    }
}
