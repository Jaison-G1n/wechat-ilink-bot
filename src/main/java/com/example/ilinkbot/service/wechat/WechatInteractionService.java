package com.example.ilinkbot.service.wechat;

import com.example.ilinkbot.config.WechatInteractionProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.exception.ILinkException;
import java.io.IOException;
import java.util.function.Supplier;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class WechatInteractionService {

    private final ILinkClient client;

    private final ChatMessagePersistenceService chatMessagePersistenceService;

    private final WechatInteractionProperties properties;

    public void startTyping(String userId) {
        if (!properties.isTypingEnabled() || !StringUtils.hasText(userId)) {
            return;
        }
        try {
            client.startTyping(userId);
        } catch (IOException | RuntimeException e) {
            log.warn("Failed to start typing indicator, userId={}", userId, e);
        }
    }

    public void stopTyping(String userId) {
        if (!properties.isTypingEnabled() || !StringUtils.hasText(userId)) {
            return;
        }
        try {
            client.stopTyping(userId);
        } catch (IOException | RuntimeException e) {
            log.warn("Failed to stop typing indicator, userId={}", userId, e);
        }
    }

    public <T> T withTyping(String userId, Supplier<T> action) {
        startTyping(userId);
        try {
            return action.get();
        } finally {
            stopTyping(userId);
        }
    }

    public String processingNotice(ProcessingKind kind) {
        if (!properties.isProcessingNoticesEnabled()) {
            return "";
        }
        return properties.noticeFor(kind);
    }

    public void sendProcessingNotice(String userId, ProcessingKind kind) {
        String notice = processingNotice(kind);
        if (StringUtils.hasText(notice)) {
            sendText(userId, notice);
        }
    }

    public void sendText(String userId, String text) {
        try {
            client.sendText(userId, text);
            chatMessagePersistenceService.saveOutboundText(userId, text);
            log.info("Sent text reply userId={} length={}", userId, text == null ? 0 : text.length());
        } catch (ILinkException e) {
            chatMessagePersistenceService.saveFailedOutboundText(userId, text, e.getMessage());
            log.error("iLink text send failed userId={}", userId, e);
        } catch (IOException e) {
            chatMessagePersistenceService.saveFailedOutboundText(userId, text, e.getMessage());
            log.error("Text send failed userId={}", userId, e);
        }
    }

    public Optional<ChatMessageRecord> saveInboundIfAbsent(String userId, String platformMessageId, String turnId, ChatMessageType type, String content) {
        return chatMessagePersistenceService.saveInboundIfAbsent(userId, platformMessageId, turnId, type, content);
    }

    public boolean sendImage(String userId, GeneratedImage image, String fileName, String description) {
        try {
            client.sendImage(userId, image.bytes(), fileName, description);
            log.info("Sent image userId={} format={} size={}", userId, image.format(), image.size());
            return true;
        } catch (IOException | RuntimeException e) {
            log.error("Image send failed userId={}", userId, e);
            return false;
        }
    }

    public VoiceDeliveryResult sendAudioFile(String userId, GeneratedAudio audio, String fileName, String description) {
        try {
            client.sendFile(userId, audio.bytes(), fileName, description);
            log.info("Sent audio file userId={} fileName={} size={}", userId, fileName, audio.bytes().length);
            return VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        } catch (IOException | RuntimeException e) {
            log.error("Audio file send failed userId={}", userId, e);
            return VoiceDeliveryResult.failed(
                    VoiceDeliveryMode.AUDIO_FILE_AND_TEXT,
                    VoiceDeliveryMode.TEXT_ONLY,
                    "SEND_AUDIO_FILE_FAILED",
                    "sendFile failed"
            );
        }
    }

    public VoiceDeliveryResult sendNativeVoice(
            VoiceReplyRequestContext requestContext,
            GeneratedVoice generatedVoice,
            String transcriptText
    ) {
        try {
            client.sendVoice(
                    requestContext.userId(),
                    generatedVoice.bytes(),
                    generatedVoice.fileName(),
                    generatedVoice.durationMs(),
                    generatedVoice.sampleRate(),
                    requestContext.contextToken(),
                    generatedVoice.encodeType(),
                    generatedVoice.bitsPerSample(),
                    transcriptText
            );
            return VoiceDeliveryResult.accepted(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL);
        } catch (IOException | RuntimeException e) {
            log.error("Native voice send failed userId={}", requestContext.userId(), e);
            return VoiceDeliveryResult.failed(
                    VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL,
                    VoiceDeliveryMode.AUDIO_FILE_AND_TEXT,
                    "SEND_VOICE_FAILED",
                    "sendVoice failed"
            );
        }
    }

    public VideoSendResult sendVideo(
            String userId,
            byte[] videoBytes,
            String fileName,
            int durationMs,
            VoiceReplyProperties.VideoDeliveryMode deliveryMode
    ) {
        if (!isMp4(videoBytes) || !StringUtils.hasText(userId) || durationMs <= 0) {
            return VideoSendResult.failed("INVALID_VIDEO");
        }
        String normalizedFileName = normalizedVideoFileName(fileName);
        VoiceReplyProperties.VideoDeliveryMode mode = deliveryMode == null
                ? VoiceReplyProperties.VideoDeliveryMode.AUTO
                : deliveryMode;
        if (mode == VoiceReplyProperties.VideoDeliveryMode.FILE) {
            return sendVideoFile(userId, videoBytes, normalizedFileName);
        }

        VideoSendResult nativeResult = sendNativeVideo(userId, videoBytes, normalizedFileName, durationMs);
        if (nativeResult.accepted() || mode == VoiceReplyProperties.VideoDeliveryMode.NATIVE) {
            return nativeResult;
        }
        log.warn("Native video unavailable, falling back to file attachment user={}", mask(userId));
        return sendVideoFile(userId, videoBytes, normalizedFileName);
    }

    private VideoSendResult sendNativeVideo(String userId, byte[] bytes, String fileName, int durationMs) {
        try {
            client.sendVideo(userId, bytes, fileName, durationMs, "");
            log.info(
                    "Video sent user={} mode=NATIVE_VIDEO fileName={} size={} durationMs={} contextTokenSource=SDK_LATEST",
                    mask(userId), fileName, bytes.length, durationMs
            );
            return VideoSendResult.accepted(VideoSendMode.NATIVE_VIDEO);
        } catch (IOException | RuntimeException e) {
            log.warn("Native video send failed user={} errorType={}", mask(userId), e.getClass().getSimpleName());
            log.debug("Native video send failure detail user={}", mask(userId), e);
            return VideoSendResult.failed("SEND_NATIVE_VIDEO_FAILED");
        }
    }

    private VideoSendResult sendVideoFile(String userId, byte[] bytes, String fileName) {
        try {
            client.sendFile(userId, bytes, fileName, "");
            log.info("Video sent user={} mode=FILE_ATTACHMENT fileName={} size={}", mask(userId), fileName, bytes.length);
            return VideoSendResult.accepted(VideoSendMode.FILE_ATTACHMENT);
        } catch (IOException | RuntimeException e) {
            log.warn("Video file attachment send failed user={} errorType={}", mask(userId), e.getClass().getSimpleName());
            log.debug("Video file attachment failure detail user={}", mask(userId), e);
            return VideoSendResult.failed("SEND_VIDEO_FILE_FAILED");
        }
    }

    private boolean isMp4(byte[] bytes) {
        return bytes != null && bytes.length >= 12
                && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
    }

    private String normalizedVideoFileName(String fileName) {
        if (!StringUtils.hasText(fileName)) return "字幕视频.mp4";
        String value = fileName.trim().replaceAll("[\\\\/:*?\"<>|]", "");
        return value.toLowerCase().endsWith(".mp4") ? value : value + ".mp4";
    }

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }

    public enum VideoSendMode {
        NATIVE_VIDEO,
        FILE_ATTACHMENT,
        NONE
    }

    public record VideoSendResult(boolean accepted, VideoSendMode mode, String errorCode) {
        public static VideoSendResult accepted(VideoSendMode mode) {
            return new VideoSendResult(true, mode, null);
        }

        public static VideoSendResult failed(String errorCode) {
            return new VideoSendResult(false, VideoSendMode.NONE, errorCode);
        }
    }
}
