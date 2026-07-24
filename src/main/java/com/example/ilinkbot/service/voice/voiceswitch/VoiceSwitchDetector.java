package com.example.ilinkbot.service.voice.voiceswitch;

import java.util.regex.Pattern;

/**
 * Detects whether a user's text message is a voice switch request.
 * Matches patterns like "换成温柔声音", "切换为活泼声音", "使用自然声音" etc.
 */
public class VoiceSwitchDetector {

    // Pattern: optional prefix + style keyword + optional "的" + optional "声音" suffix
    // Examples: "换成温柔声音", "切换为活泼的", "使用自然声音", "改为温柔风格"
    private static final Pattern SWITCH_PATTERN = Pattern.compile(
            "(?i)(?:换成|切换为|切换成|改为|改用|使用|设置为|设定为|选择|用)(.{1,8}?)(?:声音|风格|音色)?(?:$|[，。！？,.!?\\s])"
    );

    // Additional simpler patterns for direct matching
    private static final Pattern DIRECT_PATTERN = Pattern.compile(
            "(?i)(?:声音切换|切换声音|换声音|变声音|音色切换)"
    );

    /**
     * Detect if the given text is a voice switch request and extract the voice style keyword.
     *
     * @param text the user's message
     * @return the extracted style keyword, or null if not a voice switch request
     */
    public String detectKeyword(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }

        String normalized = text.replaceAll("\\s+", "").trim();

        // Try main pattern
        var matcher = SWITCH_PATTERN.matcher(normalized);
        if (matcher.find()) {
            String keyword = matcher.group(1).trim();
            if (!keyword.isEmpty()) {
                return keyword;
            }
        }

        // Try direct pattern (e.g. "声音切换温柔")
        if (DIRECT_PATTERN.matcher(normalized).find()) {
            String rest = DIRECT_PATTERN.matcher(normalized).replaceAll("");
            if (!rest.isEmpty()) {
                return rest.trim();
            }
        }

        return null;
    }

    /**
     * Simple boolean check if text is a voice switch request.
     */
    public boolean isVoiceSwitchRequest(String text) {
        return detectKeyword(text) != null;
    }
}
