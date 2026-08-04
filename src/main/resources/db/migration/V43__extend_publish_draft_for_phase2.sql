ALTER TABLE publish_draft ADD COLUMN generation_version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE publish_draft ADD COLUMN knowledge_citations_json TEXT NOT NULL DEFAULT '[]';
ALTER TABLE publish_draft ADD COLUMN version INTEGER NOT NULL DEFAULT 1;
