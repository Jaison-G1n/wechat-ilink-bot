package com.example.ilinkbot.db.model.skill;

import java.time.Instant;

public record SkillIdempotencyRecord(
        String idempotencyKey,
        long userId,
        String skillCode,
        String actionCode,
        String requestFingerprint,
        String status,
        String resultReference,
        Instant createdAt,
        Instant completedAt
) {
}
