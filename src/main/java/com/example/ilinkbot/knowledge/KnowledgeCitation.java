package com.example.ilinkbot.knowledge;

public record KnowledgeCitation(
        long documentId,
        long chunkId,
        String title,
        String knowledgePackage,
        String snippet
) {
}
