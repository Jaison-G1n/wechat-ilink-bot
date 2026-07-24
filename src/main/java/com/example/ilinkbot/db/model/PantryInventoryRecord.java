package com.example.ilinkbot.db.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PantryInventoryRecord(
        long id,
        long userId,
        String originalName,
        String normalizedName,
        BigDecimal quantity,
        String unit,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {}

