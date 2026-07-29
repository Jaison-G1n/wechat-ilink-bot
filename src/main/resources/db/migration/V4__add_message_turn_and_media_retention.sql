ALTER TABLE chat_message ADD COLUMN turn_id TEXT;
ALTER TABLE chat_message ADD COLUMN reply_to_message_id INTEGER;
ALTER TABLE chat_message ADD COLUMN updated_at TEXT;
UPDATE chat_message SET updated_at = created_at WHERE updated_at IS NULL;

ALTER TABLE media_metadata ADD COLUMN original_file_name TEXT;
ALTER TABLE media_metadata ADD COLUMN storage_path TEXT;
ALTER TABLE media_metadata ADD COLUMN display_file_name TEXT;
ALTER TABLE media_metadata ADD COLUMN file_extension TEXT;
ALTER TABLE media_metadata ADD COLUMN duration_ms INTEGER;
ALTER TABLE media_metadata ADD COLUMN sample_rate INTEGER;
ALTER TABLE media_metadata ADD COLUMN audio_codec TEXT;
ALTER TABLE media_metadata ADD COLUMN transcript_text TEXT;
ALTER TABLE media_metadata ADD COLUMN status TEXT NOT NULL DEFAULT 'STORED';
ALTER TABLE media_metadata ADD COLUMN expires_at TEXT;
ALTER TABLE media_metadata ADD COLUMN deleted_at TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS uk_chat_message_platform_message_id
    ON chat_message(external_message_id)
    WHERE external_message_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_chat_message_user_turn_id ON chat_message(user_id, turn_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_turn_id ON chat_message(turn_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_reply_to ON chat_message(reply_to_message_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_user_direction_created ON chat_message(user_id, direction, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uk_media_metadata_storage_path
    ON media_metadata(storage_path)
    WHERE storage_path IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_media_metadata_status_expires ON media_metadata(status, expires_at);
