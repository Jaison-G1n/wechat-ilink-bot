package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@Data
@ConfigurationProperties(prefix = "tts")
public class TextToSpeechProperties {

    private boolean enabled = false;

    private String provider = "dashscope";

    private String apiKey;

    private String baseUrl = "https://dashscope.aliyuncs.com/api/v1";

    private Model model = new Model();

    private Request request = new Request();

    @Data
    public static class Model {
        private String name = "qwen3-tts-instruct-flash-2026-01-26";
        private String voiceId;
        private String preferredFormat = "wav";
        private int preferredSampleRate = 24000;
    }

    @Data
    public static class Request {
        private Duration timeout = Duration.ofSeconds(60);
        private int maxTextCharacters = 1000;
        private int maxWeightedCharacters = 560;
        private long maxDownloadBytes = 10 * 1024 * 1024;
    }

    public boolean hasConfiguredVoice() {
        return StringUtils.hasText(model.voiceId);
    }

    public String maskedVoiceId() {
        if (!StringUtils.hasText(model.voiceId)) {
            return "";
        }
        String voiceId = model.voiceId.trim();
        if (voiceId.length() <= 8) {
            return "****";
        }
        return voiceId.substring(0, 4) + "****" + voiceId.substring(voiceId.length() - 4);
    }
}
