package com.example.ilinkbot.intent;

import org.springframework.util.StringUtils;

public record SemanticTextIntent(
        SemanticTextIntentType type,
        String text
) {

    public static SemanticTextIntent chat() {
        return new SemanticTextIntent(SemanticTextIntentType.CHAT, "");
    }

    public static SemanticTextIntent unknown() {
        return new SemanticTextIntent(SemanticTextIntentType.UNKNOWN, "");
    }

    public String effectiveText(String fallback) {
        return StringUtils.hasText(text) ? text.trim() : fallback;
    }
}
