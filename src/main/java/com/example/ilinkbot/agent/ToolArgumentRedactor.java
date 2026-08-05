package com.example.ilinkbot.agent;

import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** 参数/结果脱敏：移除 API Key、Cookie、Token、密码等敏感值。 */
@Component
public class ToolArgumentRedactor {

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(\"(?:api[_ -]?key|password|passwd|token|cookie|secret|authorization|auth_header)\"\\s*:\\s*\")[^\"]+(\")");
    private static final Pattern SENSITIVE_URL = Pattern.compile(
            "(?i)(https?://[^/\\s:@]+:)([^@\\s/]+)(@)");

    public String redact(String value) {
        if (value == null) {
            return "";
        }
        String masked = SENSITIVE_KEY.matcher(value).replaceAll("$1***$2");
        return SENSITIVE_URL.matcher(masked).replaceAll("$1***$3");
    }
}
