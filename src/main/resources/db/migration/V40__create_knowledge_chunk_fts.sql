CREATE VIRTUAL TABLE knowledge_chunk_fts USING fts5(
    chunk_id UNINDEXED,
    content,
    heading,
    tags,
    knowledge_package UNINDEXED,
    tokenize = 'trigram'
);
