CREATE TABLE recipe_pantry(

    id INTEGER PRIMARY KEY AUTOINCREMENT,

    requirement_id INTEGER NOT NULL,

    name TEXT NOT NULL,

    quantity TEXT

);