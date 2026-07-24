package com.example.ilinkbot.service.voice.voiceswitch;

/**
 * Enumeration of voice styles that can be selected by users.
 * Each style maps to a set of Chinese descriptions and a default voice ID.
 */
public enum VoiceStyle {

    GENTLE("温柔", "Cherry"),
    CUTE("可爱", "Emma"),
    CALM("安静", "Stella"),
    LIVELY("活泼", "Olivia"),
    MATURE("成熟", "Ethan"),
    NATURAL("自然", "Luna");

    private final String displayName;
    private final String defaultVoiceId;

    VoiceStyle(String displayName, String defaultVoiceId) {
        this.displayName = displayName;
        this.defaultVoiceId = defaultVoiceId;
    }

    public String displayName() {
        return displayName;
    }

    public String defaultVoiceId() {
        return defaultVoiceId;
    }

    /**
     * Find a VoiceStyle by its display name (e.g. "温柔").
     */
    public static VoiceStyle fromDisplayName(String displayName) {
        for (VoiceStyle style : values()) {
            if (style.displayName.equals(displayName)) {
                return style;
            }
        }
        return null;
    }

    /**
     * Find a VoiceStyle that matches any keyword in the given text.
     */
    public static VoiceStyle matchKeyword(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.replaceAll("\\s+", "").toLowerCase();
        for (VoiceStyle style : values()) {
            if (normalized.contains(style.displayName)) {
                return style;
            }
        }
        return null;
    }
}
