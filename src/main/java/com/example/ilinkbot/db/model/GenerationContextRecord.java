package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record GenerationContextRecord(
        long id,
        long userId,
        String latestPrompt,
        String latestSize,
        String latestImageUrl,
        Long latestTaskId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
