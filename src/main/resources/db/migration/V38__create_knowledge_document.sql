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
