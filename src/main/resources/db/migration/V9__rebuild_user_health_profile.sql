-- SQLite does not safely alter the existing CHECK/NULL constraints in place.
CREATE TABLE user_health_profile_v9 (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    weight_kg REAL,
    height_cm REAL,
    age INTEGER,
    gender TEXT,
    activity_level TEXT,
    goal TEXT,
    dietary_restrictions TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_profile_user FOREIGN KEY (user_id) REFERENCES bot_user(id),
    CONSTRAINT uk_health_profile_user UNIQUE (user_id),
    CONSTRAINT ck_health_profile_activity CHECK (
        activity_level IS NULL OR activity_level IN (
            'SEDENTARY','LIGHTLY_ACTIVE','MODERATELY_ACTIVE','VERY_ACTIVE','EXTRA_ACTIVE','EXTREMELY_ACTIVE'
        )
    ),
    CONSTRAINT ck_health_profile_goal CHECK (
        goal IS NULL OR goal IN ('FAT_LOSS','MAINTENANCE','MUSCLE_GAIN','MAINTAIN','WEIGHT_GAIN')
    ),
    CONSTRAINT ck_health_profile_gender CHECK (gender IS NULL OR gender IN ('MALE','FEMALE')),
    CONSTRAINT ck_health_profile_weight CHECK (weight_kg IS NULL OR (weight_kg > 0 AND weight_kg <= 500)),
    CONSTRAINT ck_health_profile_height CHECK (height_cm IS NULL OR (height_cm > 0 AND height_cm <= 300)),
    CONSTRAINT ck_health_profile_age CHECK (age IS NULL OR (age >= 0 AND age <= 120))
);

INSERT INTO user_health_profile_v9 (
    id, user_id, weight_kg, height_cm, age, gender, activity_level, goal,
    dietary_restrictions, created_at, updated_at
)
SELECT
    id, user_id, weight_kg, height_cm, age, gender, activity_level, goal,
    NULL, created_at, updated_at
FROM user_health_profile;

DROP TABLE user_health_profile;
ALTER TABLE user_health_profile_v9 RENAME TO user_health_profile;

