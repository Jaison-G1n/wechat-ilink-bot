package com.example.ilinkbot.service.voice.voiceswitch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Orchestrates voice switch detection, classification, and confirmation.
 * This is the main entry point for voice switch functionality.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VoiceSwitchHandler {

    private final VoiceSelector voiceSelector;

    /**
     * Handle a potential voice switch request from the user.
     *
     * @param text the user's message
     * @return VoiceSwitchResult indicating whether a switch was detected and handled
     */
    public VoiceSwitchResult handle(String text) {
        log.info("Voice switch handler processing textLength={}", text == null ? 0 : text.length());

        if (text == null || text.isBlank()) {
            return VoiceSwitchResult.notSwitched();
        }

        // Detect voice switch request and classify the voice style
        VoiceSwitchDetector detector = new VoiceSwitchDetector();
        String keyword = detector.detectKeyword(text);
        VoiceStyle style = keyword != null ? VoiceStyle.matchKeyword(keyword) : null;
        if (style == null) {
            style = VoiceStyle.matchKeyword(text);
        }
        if (style == null) {
            log.info("No voice style detected textLength={}", text.length());
            return VoiceSwitchResult.notSwitched();
        }

        // Map style to voice ID
        String voiceId = voiceSelector.selectVoiceId(style);
        if (voiceId == null || voiceId.isBlank()) {
            log.warn("No voice ID available for style={}", style);
            return VoiceSwitchResult.notSwitched();
        }

        // Build confirmation text
        String confirmationText = voiceSelector.buildConfirmationText(style);

        log.info("Voice switch detected style={} voiceId={}", style, voiceId);
        return VoiceSwitchResult.switched(style, voiceId, confirmationText);
    }
}
