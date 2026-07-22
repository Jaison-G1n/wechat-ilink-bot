package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "weather")
public class WeatherProperties {

    private String apiHost = "";

    private String apiKey = "";

    private Duration timeout = Duration.ofSeconds(10);
}
