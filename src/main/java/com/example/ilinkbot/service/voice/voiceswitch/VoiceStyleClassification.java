package com.example.ilinkbot.service.voice.voiceswitch;

/**
 * Classifies user input into a VoiceStyle using keyword matching.
 * The classifier extracts the style keyword and maps it to the corresponding VoiceStyle enum.
 */
public class VoiceStyleClassification {

    private final VoiceSwitchDetector detector;

    public VoiceStyleClassification() {
        this.detector = new VoiceSwitchDetector();
    }

    /**
     * Classify the given text into a VoiceStyle.
     *
     * @param text the user's message
     * @return the classified VoiceStyle, or null if no voice style is recognized
     */
    public VoiceStyle classify(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }

        // First try matching the keyword from the switch pattern
        String keyword = detector.detectKeyword(text);
        if (keyword == null) {
            return null;
        }

        // Match the keyword against known voice styles
        VoiceStyle style = VoiceStyle.matchKeyword(keyword);
        if (style != null) {
            return style;
        }

        // If keyword didn't match any style, try matching the full text
        return VoiceStyle.matchKeyword(text);
    }

    /**
     * Check if the text is a voice switch request.
     */
    public boolean isVoiceSwitchRequest(String text) {
        return detector.isVoiceSwitchRequest(text);
    }
}
