package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import java.time.OffsetDateTime;

/** Persisted publishing session. Draft fields are snapshots to keep one session reproducible. */
public record PublishSessionRecord(
        String id,
        long userId,
        String draftId,
        int draftVersion,
        String title,
        String content,
        String topicsJson,
        String mediaUrlsJson,
        String tokenHash,
        PublishSessionStatus status,
        OffsetDateTime expiresAt,
        OffsetDateTime startedAt,
        OffsetDateTime confirmedAt,
        String postUrl,
        String failureCode,
        String failureMessage,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
