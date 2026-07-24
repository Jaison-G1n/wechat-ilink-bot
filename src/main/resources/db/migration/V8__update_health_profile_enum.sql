-- Migrate user_health_profile CHECK constraints to match Phase 5 enum values
-- SQLite: recreate table to update CHECK constraints

CREATE TABLE IF NOT EXISTS user_health_profile_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    weight_kg REAL NOT NULL,
    height_cm REAL,
    age INTEGER,
    gender TEXT,
    activity_level TEXT NOT NULL DEFAULT 'MODERATELY_ACTIVE',
    goal TEXT NOT NULL DEFAULT 'MAINTAIN',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_profile_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT uk_health_profile_user UNIQUE (user_id),
    CONSTRAINT ck_health_profile_activity CHECK (activity_level IN ('SEDENTARY','LIGHTLY_ACTIVE','MODERATELY_ACTIVE','VERY_ACTIVE','EXTREMELY_ACTIVE')),
    CONSTRAINT ck_health_profile_goal CHECK (goal IN ('FAT_LOSS','MAINTAIN','MUSCLE_GAIN')),
    CONSTRAINT ck_health_profile_gender CHECK (gender IN ('MALE','FEMALE'))
);

INSERT INTO user_health_profile_new
SELECT
    id, user_id, weight_kg, height_cm, age, gender,
    CASE activity_level
        WHEN 'LIGHT' THEN 'LIGHTLY_ACTIVE'
        WHEN 'MODERATE' THEN 'MODERATELY_ACTIVE'
        WHEN 'ACTIVE' THEN 'VERY_ACTIVE'
        WHEN 'VERY_ACTIVE' THEN 'EXTREMELY_ACTIVE'
        ELSE activity_level
    END,
    CASE goal
        WHEN 'LOSE_WEIGHT' THEN 'FAT_LOSS'
        WHEN 'BUILD_MUSCLE' THEN 'MUSCLE_GAIN'
        ELSE goal
    END,
    created_at, updated_at
FROM user_health_profile;

DROP TABLE user_health_profile;
ALTER TABLE user_health_profile_new RENAME TO user_health_profile;
