CREATE TABLE cooking_requirement(

id INTEGER PRIMARY KEY AUTOINCREMENT,

people_count INTEGER,

budget DOUBLE,

taste TEXT,

avoid_food TEXT,

dish_requirement TEXT,

create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP

);

INSERT INTO cooking_requirement
(
people_count,
budget,
taste,
avoid_food,
dish_requirement
)
VALUES
(
3,
100,
'家常菜',
'辣',
'两荤一素'
);



CREATE TABLE IF NOT EXISTS pantry_item(

    id INTEGER PRIMARY KEY AUTOINCREMENT,

    name TEXT,

    quantity TEXT
);


INSERT INTO pantry_item
(name,quantity)
VALUES
('鸡蛋','5个'),
('番茄','3个'),
('白菜','半颗');



CREATE TABLE IF NOT EXISTS recipe_result(

    id INTEGER PRIMARY KEY AUTOINCREMENT,

    menu TEXT,

    missing TEXT,

    status TEXT

);

CREATE TABLE IF NOT EXISTS recipe_pantry(

id INTEGER PRIMARY KEY AUTOINCREMENT,

requirement_id INTEGER,

name TEXT,

quantity TEXT

);