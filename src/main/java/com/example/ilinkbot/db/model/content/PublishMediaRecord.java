package com.example.ilinkbot.db.model.content;

import java.time.OffsetDateTime;

public record PublishMediaRecord(
    long id,
    long draftId,
    String mediaUrl,
    String imagePrompt,
    String mediaType,
    int sortOrder,
    OffsetDateTime createdAt
) {}
