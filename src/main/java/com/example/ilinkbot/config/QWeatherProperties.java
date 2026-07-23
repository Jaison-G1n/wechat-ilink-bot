package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** 和风天气 API Host、API Key 及请求超时配置。 */
@Data
@ConfigurationProperties(prefix = "qweather")
public class QWeatherProperties {

    private boolean enabled;
    private String apiHost;
    private String apiKey;
    private Duration timeout = Duration.ofSeconds(10);

    /** 返回当前配置不可用于请求的原因，空字符串表示配置有效。 */
    public String validationError() {
        if (!enabled) {
            return "天气查询功能未启用";
        }
        if (!StringUtils.hasText(apiHost)) {
            return "和风天气 API Host 未配置";
        }
        if (!StringUtils.hasText(apiKey)) {
            return "和风天气 API Key 未配置";
        }
        return "";
    }

    /** 移除 API Host 末尾斜杠，防止请求路径出现双斜杠。 */
    public String normalizedApiHost() {
        String host = apiHost == null ? "" : apiHost.trim();
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }
}
