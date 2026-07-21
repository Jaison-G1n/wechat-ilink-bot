package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.ImageGenerationStatus;
import com.example.ilinkbot.db.enums.ModelProvider;
import java.time.OffsetDateTime;

public record ImageGenerationTaskRecord(
        long id,
        long userId,
        Long sourceMessageId,
        ModelProvider provider,
        String modelName,
        String providerTaskId,
        ImageGenerationStatus status,
        String prompt,
        String negativePrompt,
        String imageUrl,
        String requestedSize,
        String errorCode,
        String errorMessage,
        OffsetDateTime submittedAt,
        OffsetDateTime completedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
