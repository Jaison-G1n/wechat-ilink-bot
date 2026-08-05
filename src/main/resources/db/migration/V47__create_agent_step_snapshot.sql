CREATE TABLE agent_step_snapshot (
    snapshot_id INTEGER PRIMARY KEY AUTOINCREMENT,
    task_id TEXT NOT NULL,
    attempt_id TEXT NOT NULL,
    parent_attempt_id TEXT,
    step_index INTEGER NOT NULL DEFAULT 0,
    user_id INTEGER,
    conversation_id TEXT DEFAULT '',
    trace_id TEXT DEFAULT '',
    tool_name TEXT NOT NULL,
    tool_version TEXT NOT NULL DEFAULT '1',
    method_signature TEXT DEFAULT '',
    argument_fingerprint TEXT NOT NULL,
    redacted_arguments TEXT NOT NULL DEFAULT '{}',
    estimated_argument_tokens INTEGER,
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED','CACHE_HIT','CANCELLED','EXPIRED')),
    result_json TEXT,
    result_type TEXT DEFAULT '',
    result_type_signature TEXT DEFAULT '',
    result_fingerprint TEXT,
    result_size_bytes INTEGER,
    estimated_result_tokens INTEGER,
    cache_eligible INTEGER NOT NULL DEFAULT 0,
    cache_hit INTEGER NOT NULL DEFAULT 0,
    source_snapshot_id INTEGER,
    expires_at TEXT,
    started_at TEXT NOT NULL,
    completed_at TEXT,
    duration_ms INTEGER,
    error_code TEXT,
    redacted_error_message TEXT DEFAULT '',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX idx_agent_step_task_attempt
    ON agent_step_snapshot (task_id, attempt_id, step_index);
CREATE INDEX idx_agent_step_user_tool_fp
    ON agent_step_snapshot (user_id, tool_name, argument_fingerprint, status);
CREATE INDEX idx_agent_step_expires
    ON agent_step_snapshot (expires_at);
CREATE INDEX idx_agent_step_trace
    ON agent_step_snapshot (trace_id);
CREATE INDEX idx_agent_step_source
    ON agent_step_snapshot (source_snapshot_id);
CREATE INDEX idx_agent_step_created
    ON agent_step_snapshot (created_at);
