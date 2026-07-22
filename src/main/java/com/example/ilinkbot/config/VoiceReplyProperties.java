package com.example.ilinkbot.config;

import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@Data
@ConfigurationProperties(prefix = "voice-reply")
public class VoiceReplyProperties {

    private boolean requestOnly = true;
    private VoiceDeliveryMode deliveryMode = VoiceDeliveryMode.AUDIO_FILE_AND_TEXT;
    private boolean sendTextBeforeNativeVoice = false;
    private boolean sendProcessingMessage = false;
    private boolean fallbackOnExplicitError = true;
    private VoiceDeliveryMode fallbackMode = VoiceDeliveryMode.AUDIO_FILE_AND_TEXT;
    private int maxDurationSeconds = 60;
    private Llm llm = new Llm();
    private Executor executor = new Executor();
    private Transcode transcode = new Transcode();
    private NativeEchoTest nativeEchoTest = new NativeEchoTest();
    private Video video = new Video();

    @Data
    public static class Executor {
        private int corePoolSize = 2;
        private int maxPoolSize = 4;
        private int queueCapacity = 20;
    }

    @Data
    public static class Llm {
        private String model = "qwen3.5-flash-2026-02-23";
        private boolean enableThinking = false;
        private int timeoutSeconds = 45;
        private int maxOutputTokens = 384;
        private int maxChineseCharacters = 240;
        private boolean retryEnabled = false;
        private String systemPrompt = """
                你正在为微信机器人生成一段将被直接朗读的语音回答。直接回答用户问题，使用自然、简洁、口语化的中文，不反问用户，不复述问题。
                不使用 Markdown、标题、编号列表、表格、代码块、URL 或 emoji；不自称姐姐、哥哥等角色；不添加“随时问我”或“还需要什么”等结尾套话。
                只保留最重要的信息。复杂问题先给简要结论，不展开成长文。默认控制在 180 到 {maxChineseCharacters} 个中文字符以内，内容应自然结束，不能突然截断。
                """;

        public Duration timeout() {
            return Duration.ofSeconds(timeoutSeconds);
        }

        public String resolvedSystemPrompt() {
            return systemPrompt.replace("{maxChineseCharacters}", String.valueOf(maxChineseCharacters));
        }

        public String validateForVoiceReply() {
            if (model == null || model.isBlank()) {
                return "voice-reply.llm.model must not be blank";
            }
            if (enableThinking) {
                return "voice-reply.llm.enable-thinking must be false for voice replies";
            }
            if (timeoutSeconds <= 0) {
                return "voice-reply.llm.timeout-seconds must be greater than zero";
            }
            if (maxOutputTokens <= 0 || maxOutputTokens > 4096) {
                return "voice-reply.llm.max-output-tokens must be between 1 and 4096";
            }
            if (maxChineseCharacters <= 0) {
                return "voice-reply.llm.max-chinese-characters must be greater than zero";
            }
            return "";
        }
    }

    @Data
    public static class Transcode {
        private boolean enabled = true;
        private String ffmpegCommand = "ffmpeg";
        private String nodeCommand = "node";
        private String silkScriptPath = "./tools/audio-codec/silk-codec.mjs";
        private int outputSampleRate = 24000;
        private Duration timeout = Duration.ofSeconds(30);
    }

    @Data
    public static class NativeEchoTest {
        private Duration ttl = Duration.ofMinutes(2);
    }

    @Data
    public static class Video {
        private boolean enabled = false;
        private Duration confirmationTtl = Duration.ofMinutes(10);
        private int width = 720;
        private int height = 1280;
        private int frameRate = 25;
        private Duration timeout = Duration.ofSeconds(60);
        private DataSize maxSize = DataSize.ofMegabytes(30);
        private String backgroundImage = "classpath:/media/voice-video-background.png";
        private String subtitleFontFamily = "Microsoft YaHei";
        private int subtitleFontSize = 42;
        private int generationConcurrency = 1;
        private String ffprobeCommand = "ffprobe";
        private VideoDeliveryMode deliveryMode = VideoDeliveryMode.AUTO;
    }

    public enum VideoDeliveryMode {
        NATIVE,
        FILE,
        AUTO
    }
}
