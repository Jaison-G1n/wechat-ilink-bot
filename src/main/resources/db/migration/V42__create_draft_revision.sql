CREATE TABLE draft_revision (
    revision_id INTEGER PRIMARY KEY AUTOINCREMENT,
    draft_id INTEGER NOT NULL,
    user_id INTEGER NOT NULL,
    field_name TEXT NOT NULL,
    old_value TEXT DEFAULT '',
    new_value TEXT DEFAULT '',
    change_source TEXT NOT NULL DEFAULT 'USER'
        CHECK (change_source IN ('USER','MODEL_REGENERATION','SYSTEM_VALIDATION')),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_draft_revision_draft FOREIGN KEY (draft_id)
        REFERENCES publish_draft(id) ON DELETE CASCADE
);

CREATE INDEX idx_draft_revision_draft_created
    ON draft_revision (draft_id, created_at);
