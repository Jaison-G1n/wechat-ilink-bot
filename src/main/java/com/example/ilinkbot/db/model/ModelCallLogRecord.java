package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.ModelCallStatus;
import com.example.ilinkbot.db.enums.ModelCapability;
import com.example.ilinkbot.db.enums.ModelProvider;
import java.time.OffsetDateTime;

public record ModelCallLogRecord(
        long id,
        Long userId,
        Long messageId,
        ModelProvider provider,
        ModelCapability capability,
        String modelName,
        ModelCallStatus status,
        String requestId,
        String errorCode,
        String errorMessage,
        Long latencyMs,
        Integer promptTokens,
        Integer completionTokens,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt
) {
}
