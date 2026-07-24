package com.example.ilinkbot.service.voice.voiceswitch;

/**
 * Maps a VoiceStyle to an actual TTS voice ID.
 */
public interface VoiceStyleMapper {

    /**
     * Map a VoiceStyle to a TTS voice ID.
     * Falls back to the style's defaultVoiceId if no custom mapping is configured.
     */
    String mapToVoiceId(VoiceStyle style);
}
