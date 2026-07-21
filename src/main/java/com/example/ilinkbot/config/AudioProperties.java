package com.example.ilinkbot.config;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@ConfigurationProperties(prefix = "audio")
public class AudioProperties {

    private boolean enabled = true;

    private long maxSizeBytes = 10 * 1024 * 1024;

    private int maxDurationMs = 120_000;

    private Duration pendingContextTtl = Duration.ofMinutes(5);

    @Min(1)
    private int maxConcurrentJobs = 1;

    @Min(1)
    private int queueCapacity = 10;

    private ModelConfig model = new ModelConfig();

    private List<String> rawAnalysisHints = List.of(
            "评价我唱歌",
            "评价唱歌",
            "听我唱歌",
            "分析我的声音",
            "分析语气",
            "情绪分析",
            "环境声",
            "背景声音",
            "这段声音"
    );

    private List<String> pendingAnalysisHints = List.of(
            "下一段唱歌",
            "下一条语音",
            "下一段语音",
            "等下我唱",
            "待会我唱"
    );

    @Data
    public static class ModelConfig {

        private boolean enabled = true;

        private String apiKey;

        private String baseUrl;

        private String model = "qwen3.5-omni-plus-2026-03-15";

        private Duration connectTimeout = Duration.ofSeconds(10);

        private Duration requestTimeout = Duration.ofSeconds(90);

        private int maxBase64Length = 10_000_000;

        private int maxReplyCharacters = 2000;

        private String defaultAudioFormat = "mp3";

        private String prompt = """
                请分析这段语音内容，并使用中文回答。

                如果用户要求评价唱歌，请重点分析音准、节奏、气息、情绪表达和可以改进的一两个点。
                如果用户要求分析环境声，请说明你能听到的主要声音和可能场景。
                如果用户要求分析语气或情绪，请给出谨慎、温和的判断，无法确定时明确说明。
                回复应简洁、自然，适合微信阅读。
                """;
    }
}
