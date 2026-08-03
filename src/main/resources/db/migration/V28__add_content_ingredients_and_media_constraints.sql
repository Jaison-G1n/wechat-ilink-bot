ALTER TABLE daily_content_plan ADD COLUMN ingredients_json TEXT NOT NULL DEFAULT '[]';

CREATE UNIQUE INDEX IF NOT EXISTS uk_publish_media_draft_url ON publish_media (draft_id, media_url);
