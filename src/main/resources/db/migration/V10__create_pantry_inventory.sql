CREATE TABLE pantry_inventory (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    original_name TEXT NOT NULL,
    normalized_name TEXT NOT NULL,
    quantity NUMERIC NOT NULL,
    unit TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_pantry_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT uk_pantry_user_name UNIQUE (user_id, normalized_name),
    CONSTRAINT ck_pantry_quantity CHECK (quantity >= 0),
    CONSTRAINT ck_pantry_name CHECK (length(trim(normalized_name)) > 0),
    CONSTRAINT ck_pantry_unit CHECK (length(trim(unit)) > 0)
);

CREATE INDEX idx_pantry_user_updated ON pantry_inventory (user_id, updated_at DESC);

