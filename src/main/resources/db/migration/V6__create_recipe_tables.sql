CREATE TABLE IF NOT EXISTS cooking_requirement (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    people_count INTEGER,
    budget DOUBLE,
    taste TEXT,
    avoid_food TEXT,
    dish_requirement TEXT,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS recipe_pantry (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    requirement_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    quantity TEXT
);

CREATE TABLE IF NOT EXISTS pantry_item (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT,
    quantity TEXT
);
