package com.example.ilinkbot.service.wechat;

import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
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

    public VoiceDeliveryResult sendAudioFile(String userId, GeneratedAudio audio) {
        return sendAudioFile(userId, audio, "AI\u8bed\u97f3\u56de\u7b54.mp3");
    }

    public VoiceDeliveryResult sendAudioFile(String userId, GeneratedAudio audio, String fileName) {
        try {
            validateMp3Audio(audio);
            return sendAudioFileInternal(userId, audio, normalizedDisplayFileName(fileName));
        } catch (IllegalArgumentException e) {
            log.warn("Voice reply MP3 file validation failed, userId={}, reason={}", userId, e.getMessage());
            return VoiceDeliveryResult.failed(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT, VoiceDeliveryMode.TEXT_ONLY,
                    "INVALID_AUDIO_FILE", "invalid mp3 audio");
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

    private void validateMp3Audio(GeneratedAudio audio) {
        if (!"mp3".equalsIgnoreCase(audio.format()) || !"audio/mpeg".equalsIgnoreCase(audio.mimeType())) {
            throw new IllegalArgumentException("audio file fallback requires real mp3 audio");
        }
        byte[] bytes = audio.bytes();
        boolean id3 = bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3';
        boolean frameSync = bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0;
        if (!id3 && !frameSync) throw new IllegalArgumentException("audio file fallback bytes are not mp3");
    }

    private String normalizedDisplayFileName(String fileName) {
        if (!StringUtils.hasText(fileName)) return "AI\u8bed\u97f3\u56de\u7b54.mp3";
        String trimmed = fileName.trim();
        return trimmed.toLowerCase().endsWith(".mp3") ? trimmed : trimmed + ".mp3";
    }

    private VoiceDeliveryResult sendAudioFileInternal(String userId, GeneratedAudio audio, String fileName) {
        if (wechatInteractionService != null) {
            return wechatInteractionService.sendAudioFile(userId, audio, fileName, AUDIO_FILE_DESCRIPTION);
        }
        try {
            client.sendFile(userId, audio.bytes(), fileName, AUDIO_FILE_DESCRIPTION);
            return VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        } catch (IOException | RuntimeException e) {
            log.error("Voice reply MP3 file send failed, userId={}", userId, e);
            return VoiceDeliveryResult.failed(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT, VoiceDeliveryMode.TEXT_ONLY,
                    "SEND_AUDIO_FILE_FAILED", "sendFile failed");
        }
    }
}
