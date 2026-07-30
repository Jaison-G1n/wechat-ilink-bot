ALTER TABLE comment_feedback
ADD COLUMN sentiment TEXT;

ALTER TABLE comment_feedback
ADD COLUMN label_tags_json TEXT;