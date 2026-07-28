package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "llm")
public class LargeLanguageModelProperties {

    private String apiKey;

    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";

    private String model = "qwen3.7-plus";

    private String plainModel = "qwen3.5-flash-2026-02-23";

    private Double temperature = 0.7;

    private String plainSystemPrompt = "Answer ordinary chat, explanations, and writing requests in concise Chinese."
            + " Do not claim to have called tools, fetched live data, generated files, or completed external actions.";

    private String systemPrompt = "你是一位温柔、成熟、耐心的知心大姐姐。";

    private Duration timeout = Duration.ofSeconds(30);

    private int maxToolIterations = 8;

    private Duration agentTimeout = Duration.ofSeconds(45);
}
