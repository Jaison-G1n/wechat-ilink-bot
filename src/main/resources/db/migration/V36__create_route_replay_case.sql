CREATE TABLE route_replay_case (
    case_id TEXT PRIMARY KEY,
    normalized_text TEXT NOT NULL,
    context_scenario TEXT DEFAULT '',
    active_skill_code TEXT,
    active_action_code TEXT,
    expected_input_schema TEXT,
    expected_relation TEXT NOT NULL,
    expected_skill_code TEXT,
    expected_action_code TEXT,
    expected_fallback TEXT,
    expected_parameters TEXT NOT NULL DEFAULT '{}',
    risk_level TEXT NOT NULL DEFAULT 'READ',
    enabled INTEGER NOT NULL DEFAULT 1,
    source TEXT DEFAULT '',
    notes TEXT DEFAULT '',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_route_replay_enabled_source ON route_replay_case (enabled, source);
