package com.example.ilinkbot.knowledge;

import java.util.List;

public record KnowledgeQuery(
        KnowledgePackage knowledgePackage,
        String keywords,
        List<String> tags,
        int topK,
        int maxCharacters
) {
    public KnowledgeQuery {
        tags = tags == null ? List.of() : List.copyOf(tags);
        topK = topK <= 0 ? 3 : topK;
    }
}
