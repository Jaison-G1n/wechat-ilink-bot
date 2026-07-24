package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** 天聚数行营养成分表 API 的地址、密钥和超时配置。 */
@Data
@ConfigurationProperties(prefix = "nutrition.tianapi")
public class NutritionProperties {

    private String baseUrl = "https://apis.tianapi.com";
    private String apiKey;
    private Duration timeout = Duration.ofSeconds(10);

    /** 返回安全的配置错误；空字符串表示配置可用。 */
    public String validationError() {
        if (!StringUtils.hasText(baseUrl)) {
            return "TianAPI nutrition base URL is not configured";
        }
        if (!StringUtils.hasText(apiKey)) {
            return "TianAPI nutrition key is not configured";
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            return "TianAPI nutrition timeout must be positive";
        }
        return "";
    }

    /** 去掉基础地址末尾的斜杠，避免拼接请求路径时出现双斜杠。 */
    public String normalizedBaseUrl() {
        String normalized = baseUrl == null ? "" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
