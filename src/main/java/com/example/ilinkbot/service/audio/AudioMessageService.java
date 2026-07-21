package com.example.ilinkbot.service.audio;

import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.model.audio.AudioDownloadResult;
import com.example.ilinkbot.model.audio.AudioPayload;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AudioMessageService {

    private final ILinkClient client;

    private final AudioProperties properties;

    private final AudioIntentDetector audioIntentDetector;

    public AudioDownloadResult download(String userId, MessageItem item) {
        if (item == null || item.getVoice_item() == null) {
            return AudioDownloadResult.failure("语音消息为空");
        }

        VoiceItem voiceItem = item.getVoice_item();
        try {
            byte[] bytes = client.downloadVoiceFromMessageItem(item);
            if (bytes == null || bytes.length == 0) {
                return AudioDownloadResult.failure("语音内容为空");
            }
            if (bytes.length > properties.getMaxSizeBytes()) {
                log.warn("语音大小超过限制，userId={}，size={}，maxSize={}", userId, bytes.length, properties.getMaxSizeBytes());
                return AudioDownloadResult.failure("语音太大");
            }
            int durationMs = voiceItem.getPlaytime() == null ? 0 : voiceItem.getPlaytime();
            if (durationMs > properties.getMaxDurationMs()) {
                log.warn("语音时长超过限制，userId={}，durationMs={}，maxDurationMs={}", userId, durationMs, properties.getMaxDurationMs());
                return AudioDownloadResult.failure("语音太长");
            }

            String format = audioIntentDetector.format(voiceItem);
            AudioPayload payload = new AudioPayload(
                    bytes,
                    format,
                    "audio/" + format,
                    durationMs,
                    voiceItem.getSample_rate() == null ? 0 : voiceItem.getSample_rate(),
                    bytes.length
            );
            log.info("语音下载成功，userId={}，format={}，size={}，durationMs={}", userId, format, bytes.length, durationMs);
            return AudioDownloadResult.success(payload);
        } catch (IOException e) {
            log.error("语音下载失败，userId={}", userId, e);
            return AudioDownloadResult.failure("语音下载失败");
        } catch (RuntimeException e) {
            log.error("语音处理失败，userId={}", userId, e);
            return AudioDownloadResult.failure("语音处理失败");
        }
    }
}
