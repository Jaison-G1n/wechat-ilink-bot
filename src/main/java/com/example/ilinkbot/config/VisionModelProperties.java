package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@ConfigurationProperties(prefix = "vision.model")
public class VisionModelProperties {

    private boolean enabled = true;

    private String apiKey;

    private String baseUrl;

    private String model = "qwen3.5-omni-plus-2026-03-15";

    private Duration connectTimeout = Duration.ofSeconds(10);

    private Duration requestTimeout = Duration.ofSeconds(90);

    private int maxBase64Length = 10_000_000;

    private int maxReplyCharacters = 2000;

    private String prompt = "请分析这张图片的主要内容，并使用中文回答。";
}
