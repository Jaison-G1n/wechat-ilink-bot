package com.example.ilinkbot.model.voice;

import java.time.Instant;

public record VoiceReplyRequestContext(
        String userId,
        String contextToken,
        String requestText,
        Instant receivedAt,
        String inboundMessageId,
        boolean subtitleVideoRequested
) {

    public VoiceReplyRequestContext(
            String userId,
            String contextToken,
            String requestText,
            Instant receivedAt,
            String inboundMessageId
    ) {
        this(userId, contextToken, requestText, receivedAt, inboundMessageId, false);
    }
}
