package com.example.ilinkbot.knowledge;

import java.time.Instant;
import java.util.List;

public record KnowledgeDocument(
        long documentId,
        String title,
        KnowledgePackage knowledgePackage,
        int version,
        String sourceType,
        String sourceReference,
        String reviewStatus,
        Instant effectiveFrom,
        Instant effectiveTo,
        List<String> tags,
        String checksum,
        Instant createdAt,
        Instant updatedAt
) {
    public KnowledgeDocument {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
