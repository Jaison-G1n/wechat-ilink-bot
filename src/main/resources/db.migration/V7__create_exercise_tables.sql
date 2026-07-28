-- 运动能量计算模块：用户健康档案、运动计划、运动记录、能量流水

CREATE TABLE IF NOT EXISTS user_health_profile (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    weight_kg REAL NOT NULL,
    height_cm REAL,
    age INTEGER,
    gender TEXT,
    activity_level TEXT NOT NULL DEFAULT 'MODERATE',
    goal TEXT NOT NULL DEFAULT 'MAINTAIN',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_profile_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT uk_health_profile_user UNIQUE (user_id),
    CONSTRAINT ck_health_profile_activity CHECK (activity_level IN ('SEDENTARY','LIGHT','MODERATE','ACTIVE','VERY_ACTIVE')),
    CONSTRAINT ck_health_profile_goal CHECK (goal IN ('LOSE_WEIGHT','MAINTAIN','BUILD_MUSCLE')),
    CONSTRAINT ck_health_profile_gender CHECK (gender IN ('MALE','FEMALE'))
);

CREATE TABLE IF NOT EXISTS workout_plan (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    total_target_calories REAL NOT NULL,
    total_estimated_calories REAL,
    plan_date TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    note TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_workout_plan_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT ck_workout_plan_status CHECK (status IN ('ACTIVE','COMPLETED','CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_workout_plan_user_date ON workout_plan (user_id, plan_date DESC);

CREATE TABLE IF NOT EXISTS workout_plan_item (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    plan_id INTEGER NOT NULL,
    exercise_type TEXT NOT NULL,
    exercise_name TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    intensity TEXT NOT NULL DEFAULT 'MEDIUM',
    estimated_calories REAL NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_plan_item_plan FOREIGN KEY (plan_id) REFERENCES workout_plan(id) ON DELETE CASCADE,
    CONSTRAINT ck_plan_item_type CHECK (exercise_type IN ('RUNNING','WALKING','CYCLING','SWIMMING','STRENGTH')),
    CONSTRAINT ck_plan_item_intensity CHECK (intensity IN ('LOW','MEDIUM','HIGH'))
);

CREATE INDEX IF NOT EXISTS idx_workout_plan_item_plan ON workout_plan_item (plan_id);

CREATE TABLE IF NOT EXISTS activity_record (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    plan_item_id INTEGER,
    exercise_type TEXT NOT NULL,
    exercise_name TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    distance_km REAL,
    intensity TEXT DEFAULT 'MEDIUM',
    actual_calories REAL NOT NULL,
    exercise_time TEXT NOT NULL,
    note TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_activity_record_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT fk_activity_record_plan_item FOREIGN KEY (plan_item_id) REFERENCES workout_plan_item(id),
    CONSTRAINT ck_activity_record_type CHECK (exercise_type IN ('RUNNING','WALKING','CYCLING','SWIMMING','STRENGTH')),
    CONSTRAINT ck_activity_record_intensity CHECK (intensity IN ('LOW','MEDIUM','HIGH'))
);

CREATE INDEX IF NOT EXISTS idx_activity_record_user_time ON activity_record (user_id, exercise_time DESC);

CREATE TABLE IF NOT EXISTS exercise_energy_ledger (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    record_date TEXT NOT NULL,
    entry_type TEXT NOT NULL,
    calories REAL NOT NULL,
    energy_direction TEXT NOT NULL,
    source_type TEXT NOT NULL,
    source_id INTEGER,
    description TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ledger_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT ck_ledger_entry_type CHECK (entry_type IN ('PLANNED','ACTUAL')),
    CONSTRAINT ck_ledger_direction CHECK (energy_direction IN ('IN','OUT')),
    CONSTRAINT ck_ledger_source_type CHECK (source_type IN ('WORKOUT_PLAN','ACTIVITY_RECORD'))
);

CREATE INDEX IF NOT EXISTS idx_ledger_user_date ON exercise_energy_ledger (user_id, record_date DESC);
