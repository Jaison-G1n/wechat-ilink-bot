package com.example.ilinkbot.knowledge;

public interface KnowledgeRetriever {

    KnowledgeContext retrieve(KnowledgeQuery query);
}
