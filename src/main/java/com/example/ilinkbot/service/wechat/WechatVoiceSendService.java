package com.example.ilinkbot.service.wechat;

import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class WechatVoiceSendService {

    public static final String AUDIO_FILE_DESCRIPTION = "";

    private final WechatInteractionService wechatInteractionService;

    private final ILinkClient client;

    @Autowired
    public WechatVoiceSendService(WechatInteractionService wechatInteractionService) {
        this.wechatInteractionService = wechatInteractionService;
        this.client = null;
    }

    public WechatVoiceSendService(ILinkClient client) {
        this.wechatInteractionService = null;
        this.client = client;
    }

    public VoiceDeliveryResult sendNativeVoice(
            VoiceReplyRequestContext requestContext,
            GeneratedVoice generatedVoice,
            String transcriptText
    ) {
        VoiceDeliveryResult result = sendNativeVoiceInternal(requestContext, generatedVoice, transcriptForSend(transcriptText), "SEND_VOICE_FAILED");
        if (result.apiAccepted()) {
            log.info(
                    "sendVoice API accepted, userId={}, durationMs={}, sampleRate={}, encodeType={}, contextTokenSource=INBOUND_MESSAGE. API accepted does not prove WeChat client rendering.",
                    requestContext.userId(),
                    generatedVoice.durationMs(),
                    generatedVoice.sampleRate(),
                    generatedVoice.encodeType()
            );
        }
        return result;
    }

    public VoiceDeliveryResult echoNativeVoice(
            VoiceReplyRequestContext requestContext,
            byte[] voiceBytes,
            String fileName,
            Integer playTimeMs,
            Integer sampleRate,
            Integer encodeType,
            Integer bitsPerSample,
            String transcriptText
    ) {
        GeneratedVoice generatedVoice = new GeneratedVoice(
                voiceBytes,
                fileName,
                "silk",
                "audio/silk",
                playTimeMs,
                sampleRate,
                encodeType,
                bitsPerSample,
                1
        );
        VoiceDeliveryResult result = sendNativeVoiceInternal(requestContext, generatedVoice, transcriptForSend(transcriptText), "ECHO_SEND_VOICE_FAILED");
        if (result.apiAccepted()) {
            log.info(
                    "Native voice echo sendVoice API accepted, userId={}, durationMs={}, sampleRate={}, encodeType={}, contextTokenSource=INBOUND_MESSAGE. API accepted does not prove WeChat client rendering.",
                    requestContext.userId(),
                    playTimeMs,
                    sampleRate,
                    encodeType
            );
        }
        return result;
    }

    public VoiceDeliveryResult sendAudioFile(String userId, GeneratedAudio audio) {
        return sendAudioFile(userId, audio, "AI\u8bed\u97f3\u56de\u7b54.mp3");
    }

    public VoiceDeliveryResult sendAudioFile(String userId, GeneratedAudio audio, String fileName) {
        try {
            validateMp3Audio(audio);
            return sendAudioFileInternal(userId, audio, normalizedDisplayFileName(fileName));
        } catch (IllegalArgumentException e) {
            log.warn("Voice reply MP3 file validation failed, userId={}, reason={}", userId, e.getMessage());
            return VoiceDeliveryResult.failed(
                    VoiceDeliveryMode.AUDIO_FILE_AND_TEXT,
                    VoiceDeliveryMode.TEXT_ONLY,
                    "INVALID_AUDIO_FILE",
                    "invalid mp3 audio"
            );
        }
    }

    public void sendAudioFileAndText(String userId, GeneratedAudio audio, String replyText, String notice) {
        VoiceDeliveryResult result = sendAudioFile(userId, audio, "AI\u8bed\u97f3\u56de\u7b54.mp3");
        if (!result.apiAccepted()) {
            sendText(userId, notice + "\n\n" + replyText);
        }
    }

    public void sendText(String userId, String text) {
        if (wechatInteractionService != null) {
            wechatInteractionService.sendText(userId, text);
            return;
        }
        try {
            client.sendText(userId, text);
        } catch (IOException | RuntimeException e) {
            log.error("Voice reply text fallback send failed, userId={}", userId, e);
        }
    }

    private String transcriptForSend(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500);
    }

    private void validateMp3Audio(GeneratedAudio audio) {
        if (!"mp3".equalsIgnoreCase(audio.format()) || !"audio/mpeg".equalsIgnoreCase(audio.mimeType())) {
            throw new IllegalArgumentException("audio file fallback requires real mp3 audio");
        }
        byte[] bytes = audio.bytes();
        boolean id3 = bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3';
        boolean frameSync = bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0;
        if (!id3 && !frameSync) {
            throw new IllegalArgumentException("audio file fallback bytes are not mp3");
        }
    }

    private String normalizedDisplayFileName(String fileName) {
        if (!StringUtils.hasText(fileName)) {
            return "AI\u8bed\u97f3\u56de\u7b54.mp3";
        }
        String trimmed = fileName.trim();
        if (!trimmed.toLowerCase().endsWith(".mp3")) {
            return trimmed + ".mp3";
        }
        return trimmed;
    }

    private VoiceDeliveryResult sendAudioFileInternal(String userId, GeneratedAudio audio, String fileName) {
        if (wechatInteractionService != null) {
            return wechatInteractionService.sendAudioFile(userId, audio, fileName, AUDIO_FILE_DESCRIPTION);
        }
        try {
            client.sendFile(userId, audio.bytes(), fileName, AUDIO_FILE_DESCRIPTION);
            log.info("Voice reply sent as MP3 file, userId={}, fileName={}, size={}", userId, fileName, audio.bytes().length);
            return VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        } catch (IOException | RuntimeException e) {
            log.error("Voice reply MP3 file send failed, userId={}", userId, e);
            return VoiceDeliveryResult.failed(
                    VoiceDeliveryMode.AUDIO_FILE_AND_TEXT,
                    VoiceDeliveryMode.TEXT_ONLY,
                    "SEND_AUDIO_FILE_FAILED",
                    "sendFile failed"
            );
        }
    }

    private VoiceDeliveryResult sendNativeVoiceInternal(
            VoiceReplyRequestContext requestContext,
            GeneratedVoice generatedVoice,
            String transcriptText,
            String errorCode
    ) {
        if (wechatInteractionService != null) {
            return wechatInteractionService.sendNativeVoice(requestContext, generatedVoice, transcriptText);
        }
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
            log.error("sendVoice failed, userId={}", requestContext.userId(), e);
            return VoiceDeliveryResult.failed(
                    VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL,
                    VoiceDeliveryMode.AUDIO_FILE_AND_TEXT,
                    errorCode,
                    "sendVoice failed"
            );
        }
    }
}
