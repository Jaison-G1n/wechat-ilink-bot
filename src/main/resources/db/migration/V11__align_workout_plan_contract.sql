CREATE TABLE workout_plan_v11 (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    total_target_calories REAL NOT NULL,
    total_estimated_calories REAL,
    plan_date TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PLANNED',
    note TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_workout_plan_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT ck_workout_plan_status CHECK (status IN ('PLANNED','ACTIVE','COMPLETED','CANCELLED'))
);

INSERT INTO workout_plan_v11 SELECT * FROM workout_plan;

CREATE TABLE workout_plan_item_v11 (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    plan_id INTEGER NOT NULL,
    exercise_type TEXT NOT NULL,
    exercise_name TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    intensity TEXT NOT NULL DEFAULT 'MODERATE',
    sets INTEGER,
    repetitions INTEGER,
    estimated_calories REAL NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_plan_item_plan FOREIGN KEY (plan_id) REFERENCES workout_plan_v11(id) ON DELETE CASCADE,
    CONSTRAINT ck_plan_item_type CHECK (exercise_type IN ('RUNNING','WALKING','CYCLING','SWIMMING','STRENGTH')),
    CONSTRAINT ck_plan_item_intensity CHECK (intensity IN ('LOW','MODERATE','HIGH'))
);

INSERT INTO workout_plan_item_v11 (
    id, plan_id, exercise_type, exercise_name, duration_minutes, intensity,
    sets, repetitions, estimated_calories, sort_order, created_at
)
SELECT id, plan_id, exercise_type, exercise_name, duration_minutes,
       CASE intensity WHEN 'MEDIUM' THEN 'MODERATE' ELSE intensity END,
       NULL, NULL, estimated_calories, sort_order, created_at
FROM workout_plan_item;

CREATE TABLE activity_record_v11 (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    plan_item_id INTEGER,
    exercise_type TEXT NOT NULL,
    exercise_name TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    distance_km REAL,
    intensity TEXT DEFAULT 'MODERATE',
    actual_calories REAL NOT NULL,
    exercise_time TEXT NOT NULL,
    note TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_activity_record_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT fk_activity_record_plan_item FOREIGN KEY (plan_item_id) REFERENCES workout_plan_item_v11(id),
    CONSTRAINT ck_activity_record_type CHECK (exercise_type IN ('RUNNING','WALKING','CYCLING','SWIMMING','STRENGTH')),
    CONSTRAINT ck_activity_record_intensity CHECK (intensity IN ('LOW','MODERATE','HIGH'))
);

INSERT INTO activity_record_v11 (
    id, user_id, plan_item_id, exercise_type, exercise_name, duration_minutes,
    distance_km, intensity, actual_calories, exercise_time, note, created_at
)
SELECT id, user_id, plan_item_id, exercise_type, exercise_name, duration_minutes,
       distance_km, CASE intensity WHEN 'MEDIUM' THEN 'MODERATE' ELSE intensity END,
       actual_calories, exercise_time, note, created_at
FROM activity_record;

DROP TABLE activity_record;
DROP TABLE workout_plan_item;
DROP TABLE workout_plan;
ALTER TABLE workout_plan_v11 RENAME TO workout_plan;
ALTER TABLE workout_plan_item_v11 RENAME TO workout_plan_item;
ALTER TABLE activity_record_v11 RENAME TO activity_record;

CREATE INDEX idx_workout_plan_user_date ON workout_plan (user_id, plan_date DESC);
CREATE INDEX idx_workout_plan_item_plan ON workout_plan_item (plan_id);
CREATE INDEX idx_activity_record_user_time ON activity_record (user_id, exercise_time DESC);
