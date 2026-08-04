package com.example.ilinkbot.db.model.skill;

import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationStatus;
import java.time.Instant;

public record SkillConfirmationRecord(
        String confirmationId,
        String sessionId,
        long userId,
        String skillCode,
        String actionCode,
        String previewHash,
        int dataVersion,
        int topicVersion,
        String tokenHash,
        ConfirmationStatus status,
        Instant expiresAt,
        Instant consumedAt,
        Instant createdAt
) {
}
