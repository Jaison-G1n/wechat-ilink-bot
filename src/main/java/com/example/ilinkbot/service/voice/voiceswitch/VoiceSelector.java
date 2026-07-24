package com.example.ilinkbot.service.voice.voiceswitch;

import com.example.ilinkbot.config.TextToSpeechProperties;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Selects the appropriate voice ID for a user based on their preferred style
 * or the system default.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VoiceSelector {

    private final VoiceStyleMapper voiceStyleMapper;
    private final TextToSpeechProperties ttsProperties;

    /**
     * Get the voice ID for a given voice style.
     */
    public String selectVoiceId(VoiceStyle style) {
        if (style == null) {
            return ttsProperties.getModel().getVoiceId();
        }
        String voiceId = voiceStyleMapper.mapToVoiceId(style);
        log.info("Voice selected style={} voiceId={}", style, voiceId);
        return voiceId;
    }

    /**
     * Get the default voice ID from configuration.
     */
    public String defaultVoiceId() {
        return ttsProperties.getModel().getVoiceId();
    }

    /**
     * Build a confirmation text for the voice switch.
     */
    public String buildConfirmationText(VoiceStyle style) {
        if (style == null) {
            return "已切换声音风格。";
        }
        return "已切换为" + style.displayName() + "声音。";
    }
}
