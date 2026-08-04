package com.example.ilinkbot.knowledge;

import java.util.List;

public record KnowledgeContext(
        boolean empty,
        List<KnowledgeChunk> chunks,
        List<KnowledgeCitation> citations,
        KnowledgeQuery query
) {
    public KnowledgeContext {
        chunks = chunks == null ? List.of() : List.copyOf(chunks);
        citations = citations == null ? List.of() : List.copyOf(citations);
    }

    public static KnowledgeContext empty(KnowledgeQuery query) {
        return new KnowledgeContext(true, List.of(), List.of(), query);
    }
}
