package com.example.ilinkbot.service.voice.voiceswitch;

/**
 * Result of a voice switch operation.
 */
public record VoiceSwitchResult(
        VoiceStyle style,
        String voiceId,
        boolean switched,
        String confirmationText
) {

    public static VoiceSwitchResult notSwitched() {
        return new VoiceSwitchResult(null, null, false, null);
    }

    public static VoiceSwitchResult switched(VoiceStyle style, String voiceId, String confirmationText) {
        return new VoiceSwitchResult(style, voiceId, true, confirmationText);
    }
}
