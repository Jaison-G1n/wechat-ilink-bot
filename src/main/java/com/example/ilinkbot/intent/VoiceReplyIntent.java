package com.example.ilinkbot.intent;

public record VoiceReplyIntent(
        VoiceReplyRequestType type,
        String cleanedText
) {

    public static VoiceReplyIntent none() {
        return new VoiceReplyIntent(VoiceReplyRequestType.NONE, "");
    }

    public static VoiceReplyIntent answerCurrent(String cleanedText) {
        return new VoiceReplyIntent(VoiceReplyRequestType.ANSWER_CURRENT, cleanedText == null ? "" : cleanedText.trim());
    }

    public static VoiceReplyIntent readText(String cleanedText) {
        return new VoiceReplyIntent(VoiceReplyRequestType.READ_TEXT, cleanedText == null ? "" : cleanedText.trim());
    }

    public static VoiceReplyIntent readLastReply() {
        return new VoiceReplyIntent(VoiceReplyRequestType.READ_LAST_REPLY, "");
    }

    public boolean voiceRequested() {
        return type != VoiceReplyRequestType.NONE;
    }
}
