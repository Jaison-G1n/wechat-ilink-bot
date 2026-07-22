package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.audio.AudioTranscodeResult;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.NativeVoiceCapability;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.service.chat.ChatService;
import com.example.ilinkbot.service.chat.LargeLanguageModelException;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.video.SubtitleVideoService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.example.ilinkbot.service.wechat.WechatVoiceSendService;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class VoiceReplyService {

    public static final String TTS_DISABLED_REPLY = "\u8bed\u97f3\u56de\u590d\u529f\u80fd\u5f53\u524d\u672a\u542f\u7528\u3002";
    public static final String MISSING_VOICE_REPLY = "\u8bed\u97f3\u56de\u590d\u5c1a\u672a\u914d\u7f6e\u97f3\u8272\uff0c\u8bf7\u8054\u7cfb\u7ba1\u7406\u5458\u3002";
    public static final String BUSY_REPLY = "\u5f53\u524d\u8bed\u97f3\u4efb\u52a1\u8f83\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";
    public static final String NO_LAST_REPLY = "\u6682\u65f6\u6ca1\u6709\u627e\u5230\u53ef\u4ee5\u6717\u8bfb\u7684\u4e0a\u4e00\u6761\u56de\u7b54\u3002";
    public static final String TTS_FAILED_REPLY = "\u8bed\u97f3\u751f\u6210\u5931\u8d25\uff0c\u5df2\u8fd4\u56de\u6587\u5b57\u7b54\u6848\u3002";
    public static final String TRANSCODE_FAILED_REPLY = "\u8bed\u97f3\u683c\u5f0f\u8f6c\u6362\u5931\u8d25\uff0c\u5df2\u8fd4\u56de\u6587\u5b57\u7b54\u6848\u3002";
    public static final String EMPTY_QUESTION_REPLY = "\u8bf7\u544a\u8bc9\u6211\u9700\u8981\u7528\u8bed\u97f3\u56de\u7b54\u7684\u95ee\u9898\u3002";
    public static final String VOICE_LLM_TIMEOUT_REPLY = "\u8fd9\u6b21\u8bed\u97f3\u56de\u7b54\u751f\u6210\u8d85\u65f6\u4e86\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";
    public static final String VOICE_LLM_TEMPORARY_FAILURE_REPLY = "\u8fd9\u6b21\u8bed\u97f3\u56de\u7b54\u6682\u65f6\u751f\u6210\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";
    public static final String VOICE_VIDEO_CONFIRMATION_REPLY = "\u9700\u8981\u6211\u5e2e\u4f60\u751f\u6210\u5e26\u5b57\u5e55\u7684\u89c6\u9891\u5417\uff1f";
    public static final String VIDEO_PROCESSING_REPLY = "\u6b63\u5728\u751f\u6210\u5b57\u5e55\u89c6\u9891\uff0c\u8bf7\u7a0d\u5019\u3002";
    public static final String VIDEO_SEND_FAILED_REPLY = "\u89c6\u9891\u53d1\u9001\u5931\u8d25\uff0c\u4f46\u4e4b\u524d\u7684\u8bed\u97f3\u6587\u4ef6\u4ecd\u7136\u53ef\u4ee5\u6b63\u5e38\u4f7f\u7528\u3002";
    public static final String VIDEO_GENERATION_FAILED_REPLY = "\u5b57\u5e55\u89c6\u9891\u751f\u6210\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5\u3002";

    private final ChatService chatService;

    private final TextToSpeechService textToSpeechService;

    private final AudioTranscodeService audioTranscodeService;

    private final WechatVoiceSendService voiceSendService;

    private final ChatMessagePersistenceService chatMessagePersistenceService;

    private final NativeVoiceTestContextStore nativeVoiceTestContextStore;

    private final TextToSpeechProperties ttsProperties;

    private final VoiceReplyProperties voiceReplyProperties;

    private final WechatInteractionService wechatInteractionService;

    private final MediaStorageService mediaStorageService;

    private final MediaMetadataPersistenceService mediaMetadataPersistenceService;

    private final FollowUpConversationService followUpConversationService;

    private final SubtitleVideoService subtitleVideoService;

    private final ThreadPoolTaskExecutor executor;

    private final ThreadPoolTaskExecutor subtitleVideoExecutor;

    @Autowired
    public VoiceReplyService(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService voiceSendService,
            ChatMessagePersistenceService chatMessagePersistenceService,
            NativeVoiceTestContextStore nativeVoiceTestContextStore,
            TextToSpeechProperties ttsProperties,
            VoiceReplyProperties voiceReplyProperties,
            WechatInteractionService wechatInteractionService,
            MediaStorageService mediaStorageService,
            MediaMetadataPersistenceService mediaMetadataPersistenceService,
            FollowUpConversationService followUpConversationService,
            SubtitleVideoService subtitleVideoService,
            @Qualifier("voiceReplyExecutor") ThreadPoolTaskExecutor executor,
            @Qualifier("subtitleVideoExecutor") ThreadPoolTaskExecutor subtitleVideoExecutor
    ) {
        this.chatService = chatService;
        this.textToSpeechService = textToSpeechService;
        this.audioTranscodeService = audioTranscodeService;
        this.voiceSendService = voiceSendService;
        this.chatMessagePersistenceService = chatMessagePersistenceService;
        this.nativeVoiceTestContextStore = nativeVoiceTestContextStore;
        this.ttsProperties = ttsProperties;
        this.voiceReplyProperties = voiceReplyProperties;
        this.wechatInteractionService = wechatInteractionService;
        this.mediaStorageService = mediaStorageService;
        this.mediaMetadataPersistenceService = mediaMetadataPersistenceService;
        this.followUpConversationService = followUpConversationService;
        this.subtitleVideoService = subtitleVideoService;
        this.executor = executor;
        this.subtitleVideoExecutor = subtitleVideoExecutor;
    }

    public VoiceReplyService(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService voiceSendService,
            ChatMessagePersistenceService chatMessagePersistenceService,
            NativeVoiceTestContextStore nativeVoiceTestContextStore,
            TextToSpeechProperties ttsProperties,
            VoiceReplyProperties voiceReplyProperties,
            WechatInteractionService wechatInteractionService,
            ThreadPoolTaskExecutor executor
    ) {
        this(
                chatService, textToSpeechService, audioTranscodeService, voiceSendService,
                chatMessagePersistenceService, nativeVoiceTestContextStore, ttsProperties, voiceReplyProperties,
                wechatInteractionService, null, null, null, null, executor, null
        );
    }

    public VoiceReplyService(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService voiceSendService,
            ChatMessagePersistenceService chatMessagePersistenceService,
            NativeVoiceTestContextStore nativeVoiceTestContextStore,
            TextToSpeechProperties ttsProperties,
            VoiceReplyProperties voiceReplyProperties,
            ThreadPoolTaskExecutor executor
    ) {
        this(
                chatService,
                textToSpeechService,
                audioTranscodeService,
                voiceSendService,
                chatMessagePersistenceService,
                nativeVoiceTestContextStore,
                ttsProperties,
                voiceReplyProperties,
                null,
                executor
        );
    }

    public String answerCurrent(VoiceReplyRequestContext requestContext) {
        String configReply = validateConfig();
        if (StringUtils.hasText(configReply)) {
            return configReply;
        }
        if (!StringUtils.hasText(requestContext.requestText())) {
            return EMPTY_QUESTION_REPLY;
        }

        return submitVoiceTask(requestContext, () -> {
            return chatService.voiceChat(requestContext.requestText());
        });
    }

    public String readText(VoiceReplyRequestContext requestContext) {
        String configReply = validateConfig();
        if (StringUtils.hasText(configReply)) {
            return configReply;
        }
        if (!StringUtils.hasText(requestContext.requestText())) {
            return EMPTY_QUESTION_REPLY;
        }

        return submitVoiceTask(requestContext, requestContext::requestText);
    }

    public String readLastReply(VoiceReplyRequestContext requestContext) {
        String configReply = validateConfig();
        if (StringUtils.hasText(configReply)) {
            return configReply;
        }

        Optional<ChatMessageRecord> latest = chatMessagePersistenceService.findLatestOutboundText(requestContext.userId());
        if (latest.isEmpty()) {
            return NO_LAST_REPLY;
        }
        return submitVoiceTask(requestContext, latest.get()::content);
    }

    private String validateConfig() {
        if (!ttsProperties.isEnabled()) {
            return TTS_DISABLED_REPLY;
        }
        if (!ttsProperties.hasConfiguredVoice()) {
            return MISSING_VOICE_REPLY;
        }
        return "";
    }

    private String submitVoiceTask(VoiceReplyRequestContext requestContext, Supplier<String> replySupplier) {
        try {
            executor.execute(() -> buildReplyAndSynthesize(requestContext, replySupplier));
            log.info("Voice reply task submitted userId={} queueSize={}", requestContext.userId(), queueSize());
            return processingNotice(ProcessingKind.VOICE_REPLY);
        } catch (RejectedExecutionException e) {
            log.warn("Voice reply queue is full userId={}", requestContext.userId());
            return BUSY_REPLY;
        }
    }

    private void buildReplyAndSynthesize(VoiceReplyRequestContext requestContext, Supplier<String> replySupplier) {
        startTyping(requestContext.userId());
        try {
            String replyText;
            try {
                replyText = replySupplier.get();
            } catch (LargeLanguageModelException e) {
                log.warn("Voice reply LLM generation failed userId={} failureCode={}", requestContext.userId(), e.code());
                log.debug("Voice reply LLM generation failure detail userId={}", requestContext.userId(), e);
                voiceSendService.sendText(requestContext.userId(), voiceLlmFailureReply(e));
                return;
            }
            if (!StringUtils.hasText(replyText)) {
                log.warn("Voice reply LLM generated empty answer userId={} failureCode=LLM_EMPTY_RESPONSE", requestContext.userId());
                voiceSendService.sendText(requestContext.userId(), VOICE_LLM_TEMPORARY_FAILURE_REPLY);
                return;
            }
            Long messageId = persistLogicalReply(requestContext.userId(), replyText);
            synthesizeAndSend(requestContext, replyText, messageId);
        } catch (RuntimeException e) {
            log.warn("Voice reply generation failed userId={} failureCode=VOICE_REPLY_GENERATION_FAILED", requestContext.userId());
            log.debug("Voice reply generation failure detail userId={}", requestContext.userId(), e);
            voiceSendService.sendText(requestContext.userId(), VOICE_LLM_TEMPORARY_FAILURE_REPLY);
        } finally {
            stopTyping(requestContext.userId());
        }
    }

    private String voiceLlmFailureReply(LargeLanguageModelException exception) {
        return "LLM_TIMEOUT".equals(exception.code())
                ? VOICE_LLM_TIMEOUT_REPLY
                : VOICE_LLM_TEMPORARY_FAILURE_REPLY;
    }

    private Long persistLogicalReply(String userId, String replyText) {
        try {
            ChatMessageRecord message = chatMessagePersistenceService.saveOutboundText(userId, replyText);
            return message == null ? null : message.id();
        } catch (RuntimeException e) {
            log.warn("Voice reply metadata unavailable user={} dedupUnavailable=false persistenceUnavailable=true", mask(userId));
            log.debug("Voice reply persistence failure detail user={}", mask(userId), e);
            return null;
        }
    }

    private void synthesizeAndSend(VoiceReplyRequestContext requestContext, String replyText, Long messageId) {
        GeneratedAudio audio;
        try {
            TtsText.PreparedText preparedText = TtsText.prepare(replyText, ttsProperties.getRequest().getMaxWeightedCharacters());
            log.info(
                    "Voice reply text sanitized originalCodePointLength={} outputCodePointLength={} truncatedByTtsSanitizer={}",
                    preparedText.originalCodePointLength(),
                    preparedText.sanitizedCodePointLength(),
                    preparedText.truncated()
            );
            if (!StringUtils.hasText(preparedText.text())) {
                log.warn("TTS_EMPTY_TEXT userId={}", requestContext.userId());
                voiceSendService.sendText(requestContext.userId(), replyText);
                return;
            }
            audio = textToSpeechService.synthesize(preparedText.text());
        } catch (RuntimeException e) {
            log.error("TTS generation failed userId={}", requestContext.userId(), e);
            voiceSendService.sendText(requestContext.userId(), TTS_FAILED_REPLY + "\n\n" + replyText);
            return;
        }

        if (shouldSendAudioFile(requestContext.userId())) {
            sendAudioFileFallback(requestContext, audio, replyText, messageId);
            return;
        }

        sendNativeVoice(requestContext, audio, replyText, messageId);
    }

    private boolean shouldSendAudioFile(String userId) {
        if (voiceReplyProperties.getDeliveryMode() == VoiceDeliveryMode.AUDIO_FILE_AND_TEXT) {
            return true;
        }
        return nativeVoiceTestContextStore.capability(userId) == NativeVoiceCapability.NOT_RENDERED;
    }

    private void sendAudioFileFallback(
            VoiceReplyRequestContext requestContext,
            GeneratedAudio audio,
            String replyText,
            Long messageId
    ) {
        String userId = requestContext.userId();
        GeneratedAudio mp3Audio;
        try {
            mp3Audio = audioTranscodeService.convertToPlayableMp3(audio);
        } catch (RuntimeException e) {
            log.error("Voice reply MP3 conversion failed userId={}", userId, e);
            voiceSendService.sendText(userId, TRANSCODE_FAILED_REPLY + "\n\n" + replyText);
            return;
        }

        String fileName = AudioFileName.generate(replyText);
        log.info("Voice audio file name generated fileNameLength={}", fileName.length());
        StoredMedia storedAudio = storeAudioForVideo(userId, mp3Audio);
        VoiceDeliveryResult result = voiceSendService.sendAudioFile(userId, mp3Audio, fileName);
        if (result.apiAccepted()) {
            afterAudioFileSent(requestContext, replyText, mp3Audio, storedAudio, messageId);
            return;
        }
        deleteQuietly(storedAudio, userId);
        voiceSendService.sendText(userId, replyText);
    }

    private StoredMedia storeAudioForVideo(String userId, GeneratedAudio mp3Audio) {
        if (!videoEnabled()) return null;
        try {
            return mediaStorageService.store(new MediaStorageRequest(
                    mp3Audio.bytes(), MediaType.AUDIO, mp3Audio.mimeType(), Instant.now()
            ));
        } catch (RuntimeException e) {
            log.warn("Voice MP3 durable storage unavailable user={} videoFollowUpRegistered=false", mask(userId));
            log.debug("Voice MP3 durable storage failure detail user={}", mask(userId), e);
            return null;
        }
    }

    private void afterAudioFileSent(
            VoiceReplyRequestContext requestContext,
            String replyText,
            GeneratedAudio mp3Audio,
            StoredMedia storedAudio,
            Long messageId
    ) {
        String userId = requestContext.userId();
        if (!videoEnabled() || storedAudio == null) return;
        saveMediaMetadata(
                messageId, MediaType.AUDIO, storedAudio, mp3Audio.durationMs(), null, null, "mp3", userId
        );
        SubtitleVideoRequest request = new SubtitleVideoRequest(
                replyText, storedAudio.relativeStoragePath(), messageId, Instant.now()
        );
        if (requestContext.subtitleVideoRequested()) {
            voiceSendService.sendText(userId, submitSubtitleVideo(userId, request));
            return;
        }
        try {
            String confirmation = followUpConversationService.register(
                    userId,
                    FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION,
                    request,
                    voiceReplyProperties.getVideo().getConfirmationTtl(),
                    "\u8bed\u97f3\u6587\u4ef6\u5df2\u7ecf\u53d1\u9001\u3002",
                    List.of(new FollowUpConversationService.Option<>(
                            "GENERATE_SUBTITLE_VIDEO",
                            "\u751f\u6210\u5e26\u5b57\u5e55\u7684\u89c6\u9891",
                            Set.of("\u8981", "\u505a", "\u505a\u5427", "\u5e2e\u6211\u505a"),
                            this::submitSubtitleVideo
                    ))
            );
            voiceSendService.sendText(userId, confirmation);
        } catch (RuntimeException e) {
            log.warn("Subtitle video follow-up registration failed user={}", mask(userId));
            log.debug("Subtitle video follow-up registration detail user={}", mask(userId), e);
        }
    }

    private String submitSubtitleVideo(String userId, SubtitleVideoRequest request) {
        try {
            subtitleVideoExecutor.execute(() -> generateAndSendSubtitleVideo(userId, request));
            return VIDEO_PROCESSING_REPLY;
        } catch (RejectedExecutionException e) {
            log.warn("Subtitle video queue is full user={}", mask(userId));
            return BUSY_REPLY;
        }
    }

    void generateAndSendSubtitleVideo(String userId, SubtitleVideoRequest request) {
        SubtitleVideoService.SubtitleVideoResult result = null;
        try {
            result = subtitleVideoService.generate(request.answerText(), request.audioStoragePath());
            byte[] videoBytes = Files.readAllBytes(mediaStorageService.resolveExisting(result.storagePath()));
            String fileName = videoFileName(request.answerText());
            WechatInteractionService.VideoSendResult sendResult = wechatInteractionService.sendVideo(
                    userId, videoBytes, fileName, result.durationMs(), voiceReplyProperties.getVideo().getDeliveryMode()
            );
            if (!sendResult.accepted()) {
                deleteVideoQuietly(result.storagePath(), userId);
                voiceSendService.sendText(userId, VIDEO_SEND_FAILED_REPLY);
                return;
            }
            StoredMedia storedVideo = new StoredMedia(
                    result.storagePath(), "video/mp4", "mp4", result.sizeBytes(), result.sha256(),
                    result.width(), result.height()
            );
            saveMediaMetadata(
                    request.messageId(), MediaType.VIDEO, storedVideo, result.durationMs(),
                    result.width(), result.height(), "aac", userId
            );
            log.info("Subtitle video delivered user={} mode={} size={}", mask(userId), sendResult.mode(), result.sizeBytes());
        } catch (IOException | RuntimeException e) {
            if (result != null) deleteVideoQuietly(result.storagePath(), userId);
            log.warn("Subtitle video generation or delivery failed user={} errorType={}", mask(userId), e.getClass().getSimpleName());
            log.debug("Subtitle video generation or delivery detail user={}", mask(userId), e);
            voiceSendService.sendText(userId, VIDEO_GENERATION_FAILED_REPLY);
        }
    }

    private void saveMediaMetadata(
            Long messageId,
            MediaType mediaType,
            StoredMedia media,
            Integer durationMs,
            Integer width,
            Integer height,
            String codec,
            String userId
    ) {
        if (messageId == null || mediaMetadataPersistenceService == null) return;
        try {
            mediaMetadataPersistenceService.saveStoredMedia(
                    messageId, mediaType, media, durationMs, width, height, codec, null
            );
        } catch (RuntimeException e) {
            log.warn("Media metadata unavailable user={} mediaType={} persistenceUnavailable=true", mask(userId), mediaType);
            log.debug("Media metadata persistence failure detail user={} mediaType={}", mask(userId), mediaType, e);
        }
    }

    private boolean videoEnabled() {
        return voiceReplyProperties.getVideo().isEnabled()
                && mediaStorageService != null
                && followUpConversationService != null
                && subtitleVideoService != null
                && subtitleVideoExecutor != null
                && wechatInteractionService != null;
    }

    private void deleteQuietly(StoredMedia media, String userId) {
        if (media != null) deleteVideoQuietly(media.relativeStoragePath(), userId);
    }

    private void deleteVideoQuietly(String storagePath, String userId) {
        try {
            mediaStorageService.delete(storagePath);
        } catch (RuntimeException e) {
            log.warn("Generated media cleanup failed user={}", mask(userId));
            log.debug("Generated media cleanup failure detail user={}", mask(userId), e);
        }
    }

    private String videoFileName(String answerText) {
        String audioFileName = AudioFileName.generate(answerText);
        return audioFileName.substring(0, audioFileName.length() - 4) + ".mp4";
    }

    private void sendNativeVoice(
            VoiceReplyRequestContext requestContext,
            GeneratedAudio audio,
            String replyText,
            Long messageId
    ) {
        GeneratedVoice generatedVoice;
        try {
            AudioTranscodeResult normalized = audioTranscodeService.normalizeForVoice(audio);
            generatedVoice = audioTranscodeService.encodeToSilk(normalized);
        } catch (RuntimeException e) {
            log.error("Voice transcode failed userId={}", requestContext.userId(), e);
            voiceSendService.sendText(requestContext.userId(), TRANSCODE_FAILED_REPLY + "\n\n" + replyText);
            return;
        }

        VoiceDeliveryResult result = voiceSendService.sendNativeVoice(requestContext, generatedVoice, replyText);
        if (!result.apiAccepted() && voiceReplyProperties.isFallbackOnExplicitError()) {
            sendAudioFileFallback(requestContext, audio, replyText, messageId);
        }
    }

    private int queueSize() {
        if (executor.getThreadPoolExecutor() == null) {
            return 0;
        }
        return executor.getThreadPoolExecutor().getQueue().size();
    }

    private String processingNotice(ProcessingKind kind) {
        if (wechatInteractionService == null) {
            return "\u6b63\u5728\u751f\u6210\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002";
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

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }

    public record SubtitleVideoRequest(String answerText, String audioStoragePath, Long messageId, Instant createdAt) {
    }

    static final class TtsText {

        static final String FALLBACK_TEXT = "语音回答内容暂时无法生成。";

        private static final Pattern CODE_BLOCK = Pattern.compile("(?s)```.*?```");
        private static final Pattern INLINE_CODE = Pattern.compile("`([^`]*)`");
        private static final Pattern URL = Pattern.compile("https?://\\S+|www\\.\\S+");
        private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
        private static final Pattern MARKDOWN_HEADING = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s*");
        private static final Pattern MARKDOWN_LIST = Pattern.compile("(?m)^\\s*(?:[-*+]\\s+|\\d+[.)、]\\s*)");
        private static final Pattern MARKDOWN_MARKERS = Pattern.compile("[*_~>#\\[\\]{}|]");
        private static final Pattern CONTROL_EXCEPT_NEWLINE = Pattern.compile("[\\p{Cntrl}&&[^\\r\\n]]");
        private static final Pattern WHITESPACE = Pattern.compile("\\s+");
        private static final Pattern SENTENCE_DELIMITER = Pattern.compile("(?<=[。！？；\\n])");
        private static final Pattern COMMA_DELIMITER = Pattern.compile("[，,、]");
        private static final Pattern LEADING_PUNCTUATION = Pattern.compile("^[\\s,，。.!！?？:：;；、\\-—_]+");
        private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[\\s,，:：;；、\\-—_]+$");
        private static final List<String> LEADING_FILLERS = List.of("当然可以", "好的", "没问题", "怎么突然", "让我来", "姐姐给你");
        private static final List<String> TRAILING_FILLERS = List.of("随时跟我说", "我帮你参谋", "还想了解什么", "需要我继续介绍吗");

        static PreparedText prepare(String text, int maxWeightedLength) {
            int originalCodePointLength = codePointLength(text);
            String cleaned = clean(text);
            int sanitizedCodePointLength = codePointLength(cleaned);
            String truncated = truncateAtSentenceBoundary(cleaned, maxWeightedLength);
            boolean truncatedFlag = !cleaned.equals(truncated);
            if (!StringUtils.hasText(truncated)) {
                truncated = FALLBACK_TEXT;
                truncatedFlag = true;
            }
            int weightedLength = weightedLength(truncated);
            log.info("TTS input prepared originalCodePointLength={} sanitizedCodePointLength={} weightedLength={} maxWeightedLength={} truncated={}", originalCodePointLength, sanitizedCodePointLength, weightedLength, maxWeightedLength, truncatedFlag);
            return new PreparedText(truncated, originalCodePointLength, sanitizedCodePointLength, weightedLength, maxWeightedLength, truncatedFlag);
        }

        static int weightedLength(String text) {
            return text == null ? 0 : text.codePoints().map(codePoint -> Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ? 2 : 1).sum();
        }

        private static String truncateAtSentenceBoundary(String text, int maxWeightedCharacters) {
            if (!StringUtils.hasText(text) || weightedLength(text) <= maxWeightedCharacters) {
                return text == null ? "" : text;
            }
            StringBuilder builder = new StringBuilder();
            for (String sentence : SENTENCE_DELIMITER.split(text)) {
                String normalized = sentence.trim();
                if (!StringUtils.hasText(normalized)) continue;
                String candidate = builder.isEmpty() ? normalized : builder + " " + normalized;
                if (weightedLength(candidate) > maxWeightedCharacters) break;
                builder.setLength(0);
                builder.append(candidate);
            }
            return !builder.isEmpty() ? trimTrailing(builder.toString()) : truncateFirstLongSentence(text.trim(), maxWeightedCharacters);
        }

        private static String truncateFirstLongSentence(String text, int maxWeightedCharacters) {
            for (String part : COMMA_DELIMITER.split(text)) {
                String trimmed = trimTrailing(part.trim());
                if (StringUtils.hasText(trimmed) && weightedLength(trimmed) <= maxWeightedCharacters) return trimmed;
            }
            StringBuilder builder = new StringBuilder();
            int total = 0;
            for (int codePoint : text.codePoints().toArray()) {
                int weight = Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ? 2 : 1;
                if (total + weight > maxWeightedCharacters) break;
                builder.appendCodePoint(codePoint);
                total += weight;
            }
            return trimTrailing(builder.toString());
        }

        private static String clean(String text) {
            if (!StringUtils.hasText(text)) return "";
            String value = CODE_BLOCK.matcher(text).replaceAll(" ");
            value = INLINE_CODE.matcher(value).replaceAll("$1");
            value = URL.matcher(value).replaceAll(" ");
            value = HTML_TAG.matcher(value).replaceAll(" ");
            value = MARKDOWN_HEADING.matcher(value).replaceAll("");
            value = MARKDOWN_LIST.matcher(value).replaceAll("");
            value = MARKDOWN_MARKERS.matcher(value).replaceAll(" ");
            value = CONTROL_EXCEPT_NEWLINE.matcher(value).replaceAll(" ");
            value = removeEmoji(value);
            value = WHITESPACE.matcher(value).replaceAll(" ").trim();
            for (String filler : LEADING_FILLERS) value = value.replace(filler, "");
            for (String filler : TRAILING_FILLERS) {
                int index = value.indexOf(filler);
                if (index >= 0) value = value.substring(0, index);
            }
            return trimTrailing(value);
        }

        private static String removeEmoji(String text) {
            StringBuilder builder = new StringBuilder();
            text.codePoints().filter(codePoint -> !(codePoint == 0x200D || codePoint == 0xFE0F || (codePoint >= 0x1F000 && codePoint <= 0x1FAFF) || (codePoint >= 0x2600 && codePoint <= 0x27BF))).forEach(builder::appendCodePoint);
            return builder.toString();
        }

        private static String trimTrailing(String text) {
            return StringUtils.hasText(text) ? TRAILING_PUNCTUATION.matcher(text).replaceAll("").trim() : "";
        }

        private static int codePointLength(String text) {
            return text == null ? 0 : text.codePointCount(0, text.length());
        }

        record PreparedText(String text, int originalCodePointLength, int sanitizedCodePointLength, int weightedLength, int maxWeightedLength, boolean truncated) {}
    }

    static final class AudioFileName {

        private static final String FALLBACK_TITLE = "AI语音回答";
        private static final Pattern CODE_BLOCK = Pattern.compile("(?s)```.*?```");
        private static final Pattern INLINE_CODE = Pattern.compile("`([^`]*)`");
        private static final Pattern URL = Pattern.compile("https?://\\S+|www\\.\\S+");
        private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
        private static final Pattern MARKDOWN_HEADING = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s*");
        private static final Pattern MARKDOWN_MARKER = Pattern.compile("[*_~>\\[\\]()]");
        private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\r\\n]]");
        private static final Pattern WHITESPACE = Pattern.compile("[\\t\\x0B\\f ]+");
        private static final Pattern ILLEGAL_FILENAME = Pattern.compile("[\\\\/:*?\"<>|]");
        private static final Pattern ENGLISH_INTRODUCTION = Pattern.compile("^([A-Za-z][A-Za-z0-9 .+#-]{1,30})\\s+(is|can)\\b.*", Pattern.CASE_INSENSITIVE);
        private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[\\s,，.。!！?？;；:：、…—\\-_]+$");
        private static final Pattern LEADING_PUNCTUATION = Pattern.compile("^[\\s,，.。!！?？;；:：、…—\\-_]+");
        private static final List<String> LEADING_FILLERS = List.of("我来给你介绍一个", "我来给你介绍一下", "下面为你介绍", "当然可以", "简单来说", "总的来说", "这个问题", "没问题", "首先", "好的");

        static String generate(String replyText) {
            String sanitized = sanitize(replyText);
            sanitized = removeLeadingFillers(sanitized);
            String segment = semanticTitle(firstSegment(sanitized));
            segment = trimPunctuation(WHITESPACE.matcher(ILLEGAL_FILENAME.matcher(segment).replaceAll("")).replaceAll("").trim());
            segment = StringUtils.hasText(segment) ? segment : FALLBACK_TITLE;
            if (segment.codePointCount(0, segment.length()) > 10) segment = segment.substring(0, segment.offsetByCodePoints(0, 10));
            return (StringUtils.hasText(trimPunctuation(segment)) ? trimPunctuation(segment) : FALLBACK_TITLE) + ".mp3";
        }

        private static String sanitize(String text) {
            if (!StringUtils.hasText(text)) return "";
            String value = CODE_BLOCK.matcher(text).replaceAll(" ");
            value = INLINE_CODE.matcher(value).replaceAll("$1");
            value = MARKDOWN_HEADING.matcher(value).replaceAll("");
            value = URL.matcher(value).replaceAll(" ");
            value = HTML_TAG.matcher(value).replaceAll(" ");
            value = MARKDOWN_MARKER.matcher(value).replaceAll("");
            value = CONTROL.matcher(value).replaceAll(" ");
            value = ILLEGAL_FILENAME.matcher(value).replaceAll("");
            return WHITESPACE.matcher(removeEmoji(value)).replaceAll(" ").trim();
        }

        private static String removeEmoji(String text) {
            StringBuilder builder = new StringBuilder();
            text.codePoints().filter(codePoint -> !(codePoint == 0x200D || codePoint == 0xFE0F || (codePoint >= 0x1F000 && codePoint <= 0x1FAFF) || (codePoint >= 0x2600 && codePoint <= 0x27BF))).forEach(builder::appendCodePoint);
            return builder.toString();
        }

        private static String removeLeadingFillers(String text) {
            String value = text == null ? "" : text.trim();
            boolean changed;
            do {
                changed = false;
                for (String filler : LEADING_FILLERS) if (value.startsWith(filler)) { value = LEADING_PUNCTUATION.matcher(value.substring(filler.length())).replaceAll("").trim(); changed = true; break; }
            } while (changed);
            return value;
        }

        private static String firstSegment(String text) {
            if (!StringUtils.hasText(text)) return "";
            for (String segment : text.split("[。.!！?？;；\\n\\r]+")) {
                String trimmed = trimPunctuation(segment);
                if (StringUtils.hasText(trimmed)) return trimmed;
            }
            return text.trim();
        }

        private static String semanticTitle(String segment) {
            if (!StringUtils.hasText(segment)) return "";
            var english = ENGLISH_INTRODUCTION.matcher(segment.trim());
            if (english.matches()) {
                String subject = english.group(1).replaceAll("\\s+", "");
                if (subject.codePointCount(0, subject.length()) >= 2) return subject + "介绍";
            }
            String compact = segment.replaceAll("\\s+", "");
            int weatherIndex = compact.indexOf("天气");
            if (weatherIndex >= 0) {
                String before = compact.substring(0, weatherIndex).replaceFirst("^(今天|明天|后天|今日|明日)", "");
                return (StringUtils.hasText(before) ? before + "天气" : compact.substring(0, weatherIndex + 2)) + "提醒";
            }
            for (String marker : List.of("是", "可以", "能够", "能")) {
                int index = compact.indexOf(marker);
                if (index > 0) {
                    String subject = trimPunctuation(compact.substring(0, index));
                    if (subject.codePointCount(0, subject.length()) >= 2) return subject + "介绍";
                }
            }
            return segment;
        }

        private static String trimPunctuation(String text) {
            if (!StringUtils.hasText(text)) return "";
            return TRAILING_PUNCTUATION.matcher(LEADING_PUNCTUATION.matcher(text).replaceAll("")).replaceAll("");
        }
    }
}
