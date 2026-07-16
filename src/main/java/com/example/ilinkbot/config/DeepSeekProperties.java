package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "deepseek")
public class DeepSeekProperties {

    private String apiKey;

    private String baseUrl = "https://api.deepseek.com";

    private String model = "deepseek-chat";

    private Double temperature = 0.7;

    private String systemPrompt = "你是一个智能助手";

    private Duration timeout = Duration.ofSeconds(30);
}
