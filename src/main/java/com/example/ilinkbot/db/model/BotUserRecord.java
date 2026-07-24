package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.BotUserStatus;
import java.time.OffsetDateTime;

public record BotUserRecord(
        long id,
        String ilinkUserId,
        String nickname,
        BotUserStatus status,
        OffsetDateTime firstSeenAt,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String preferredVoiceId
) {
}
