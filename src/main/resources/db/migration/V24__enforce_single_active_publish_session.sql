-- One draft version can have only one usable browser publishing session.
-- Closed sessions remain as history and are intentionally excluded from this index.
CREATE UNIQUE INDEX uq_publish_session_active_draft
    ON publish_session (user_id, draft_id, draft_version)
    WHERE status IN ('CREATED', 'FILLING', 'WAITING_USER_PUBLISH');
