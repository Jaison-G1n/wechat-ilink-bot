package com.example.ilinkbot.model.memory;

import java.time.Instant;

public record UserMemory(
        long memoryId,
        long userId,
        UserMemoryScope scope,
        String memoryKey,
        String value,
        String normalizedValue,
        UserMemorySource source,
        int confidence,
        boolean confirmedByUser,
        UserMemoryStatus status,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
}
