package com.example.ilinkbot.intent;

public record VoiceReplyIntent(
        VoiceReplyRequestType type,
        String cleanedText,
        boolean subtitleVideoRequested
) {

    public VoiceReplyIntent(VoiceReplyRequestType type, String cleanedText) {
        this(type, cleanedText, false);
    }

    public static VoiceReplyIntent none() {
        return new VoiceReplyIntent(VoiceReplyRequestType.NONE, "", false);
    }

    public static VoiceReplyIntent answerCurrent(String cleanedText) {
        return answerCurrent(cleanedText, false);
    }

    public static VoiceReplyIntent answerCurrent(String cleanedText, boolean subtitleVideoRequested) {
        return new VoiceReplyIntent(
                VoiceReplyRequestType.ANSWER_CURRENT,
                cleanedText == null ? "" : cleanedText.trim(),
                subtitleVideoRequested
        );
    }

    public static VoiceReplyIntent readText(String cleanedText) {
        return readText(cleanedText, false);
    }

    public static VoiceReplyIntent readText(String cleanedText, boolean subtitleVideoRequested) {
        return new VoiceReplyIntent(
                VoiceReplyRequestType.READ_TEXT,
                cleanedText == null ? "" : cleanedText.trim(),
                subtitleVideoRequested
        );
    }

    public static VoiceReplyIntent readLastReply() {
        return new VoiceReplyIntent(VoiceReplyRequestType.READ_LAST_REPLY, "", false);
    }

    public boolean voiceRequested() {
        return type != VoiceReplyRequestType.NONE;
    }
}
