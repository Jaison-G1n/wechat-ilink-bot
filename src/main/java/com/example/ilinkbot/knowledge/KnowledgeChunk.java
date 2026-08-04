package com.example.ilinkbot.knowledge;

import java.time.Instant;
import java.util.List;

public record KnowledgeChunk(
        long chunkId,
        long documentId,
        int chunkIndex,
        String heading,
        String content,
        List<String> tags,
        int tokenEstimate,
        Instant createdAt
) {
    public KnowledgeChunk {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
