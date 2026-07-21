package com.example.ilinkbot.model.voice;

public record VoiceDeliveryResult(
        boolean apiAccepted,
        String messageId,
        VoiceDeliveryMode attemptedMode,
        VoiceDeliveryMode fallbackMode,
        String errorCode,
        String errorMessage
) {

    public static VoiceDeliveryResult accepted(VoiceDeliveryMode attemptedMode) {
        return new VoiceDeliveryResult(true, null, attemptedMode, null, null, null);
    }

    public static VoiceDeliveryResult failed(VoiceDeliveryMode attemptedMode, VoiceDeliveryMode fallbackMode, String errorCode, String errorMessage) {
        return new VoiceDeliveryResult(false, null, attemptedMode, fallbackMode, errorCode, errorMessage);
    }
}
