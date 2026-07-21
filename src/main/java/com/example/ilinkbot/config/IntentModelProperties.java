package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "intent.model")
public class IntentModelProperties {

    private String apiKey;

    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";

    private String model = "qwen-flash";

    private Duration timeout = Duration.ofSeconds(5);

    private Double temperature = 0.0;

    private Integer maxTokens = 120;
}
