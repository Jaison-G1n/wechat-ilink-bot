CREATE TABLE skill_execution_audit (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trace_id TEXT NOT NULL,
    request_id TEXT DEFAULT '',
    user_id INTEGER NOT NULL,
    conversation_id TEXT DEFAULT '',
    original_text TEXT DEFAULT '',
    route_type TEXT DEFAULT '',
    route_decision TEXT DEFAULT '',
    relation TEXT DEFAULT '',
    route_reason_codes TEXT NOT NULL DEFAULT '[]',
    skill_code TEXT DEFAULT '',
    skill_version INTEGER NOT NULL DEFAULT 0,
    action_code TEXT DEFAULT '',
    risk_level TEXT DEFAULT '',
    extracted_parameters TEXT NOT NULL DEFAULT '{}',
    missing_fields TEXT NOT NULL DEFAULT '[]',
    session_state TEXT DEFAULT '',
    preview_summary TEXT DEFAULT '',
    confirmation_required INTEGER NOT NULL DEFAULT 0,
    confirmation_result TEXT DEFAULT '',
    called_services TEXT NOT NULL DEFAULT '[]',
    idempotency_key TEXT DEFAULT '',
    execution_result TEXT DEFAULT '',
    error_code TEXT DEFAULT '',
    error_message TEXT DEFAULT '',
    started_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TEXT
);

CREATE INDEX idx_skill_execution_audit_trace
    ON skill_execution_audit (trace_id);
