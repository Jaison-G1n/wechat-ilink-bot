CREATE TABLE knowledge_document (
    document_id INTEGER PRIMARY KEY AUTOINCREMENT,
    title TEXT NOT NULL,
    knowledge_package TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    source_type TEXT NOT NULL DEFAULT 'MARKDOWN',
    source_reference TEXT DEFAULT '',
    review_status TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (review_status IN ('DRAFT','REVIEWED','ACTIVE','RETIRED')),
    effective_from TEXT,
    effective_to TEXT,
    tags TEXT NOT NULL DEFAULT '[]',
    checksum TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_knowledge_document_package_status
    ON knowledge_document (knowledge_package, review_status);
CREATE INDEX idx_knowledge_document_effective
    ON knowledge_document (effective_from, effective_to);

CREATE TABLE knowledge_chunk (
    chunk_id INTEGER PRIMARY KEY AUTOINCREMENT,
    document_id INTEGER NOT NULL,
    chunk_index INTEGER NOT NULL,
    heading TEXT DEFAULT '',
    content TEXT NOT NULL,
    tags TEXT NOT NULL DEFAULT '[]',
    token_estimate INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_knowledge_chunk_document
        FOREIGN KEY (document_id) REFERENCES knowledge_document(document_id) ON DELETE CASCADE
);

CREATE INDEX idx_knowledge_chunk_document
    ON knowledge_chunk (document_id, chunk_index);

CREATE VIRTUAL TABLE knowledge_chunk_fts USING fts5(
    chunk_id UNINDEXED,
    content,
    heading,
    tags,
    knowledge_package UNINDEXED,
    tokenize = 'trigram'
);
