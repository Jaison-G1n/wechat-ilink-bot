package com.example.ilinkbot.service.voice.voiceswitch;

import com.example.ilinkbot.config.TextToSpeechProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Default implementation of VoiceStyleMapper.
 * Uses the style's defaultVoiceId, falling back to the configured TTS voice ID.
 */
@Component
@RequiredArgsConstructor
public class VoiceStyleMapperImpl implements VoiceStyleMapper {

    private final TextToSpeechProperties ttsProperties;

    @Override
    public String mapToVoiceId(VoiceStyle style) {
        if (style == null) {
            return ttsProperties.getModel().getVoiceId();
        }
        String mappedVoiceId = style.defaultVoiceId();
        if (mappedVoiceId == null || mappedVoiceId.isBlank()) {
            return ttsProperties.getModel().getVoiceId();
        }
        return mappedVoiceId;
    }
}
