package com.example.ilinkbot.model.voice;

import java.time.Instant;

public record NativeVoiceTestContext(
        String userId,
        Instant createdAt,
        Instant expiresAt
) {

    public boolean expired(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
