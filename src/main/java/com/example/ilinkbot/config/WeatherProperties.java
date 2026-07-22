package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** 和风天气 API Host、API Key 和连接/请求超时配置。 */
@Data
@ConfigurationProperties(prefix = "qweather")
public class WeatherProperties {

    private String apiHost;
    private String apiKey;
    private Duration timeout = Duration.ofSeconds(10);

    /** 返回安全的配置错误说明；空字符串表示配置可用。 */
    public String validationError() {
        if (!StringUtils.hasText(apiHost)) {
            return "QWeather API host is not configured";
        }
        if (!StringUtils.hasText(apiKey)) {
            return "QWeather API key is not configured";
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            return "QWeather timeout must be positive";
        }
        return "";
    }

    public String normalizedApiHost() {
        String normalized = apiHost == null ? "" : apiHost.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
