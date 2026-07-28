CREATE TABLE recipe_template (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL UNIQUE,
    dish_type TEXT NOT NULL CHECK (dish_type IN ('MEAT', 'VEGETABLE')),
    spicy INTEGER NOT NULL DEFAULT 0 CHECK (spicy IN (0, 1)),
    cost_tier INTEGER NOT NULL CHECK (cost_tier BETWEEN 1 AND 3),
    enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0, 1)),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE recipe_template_ingredient (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    recipe_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    quantity_per_person NUMERIC NOT NULL CHECK (quantity_per_person > 0),
    unit TEXT NOT NULL CHECK (unit IN ('g', 'ml')),
    pantry_staple INTEGER NOT NULL DEFAULT 0 CHECK (pantry_staple IN (0, 1)),
    sort_order INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT fk_recipe_template_ingredient
        FOREIGN KEY (recipe_id) REFERENCES recipe_template(id) ON DELETE CASCADE
);

CREATE INDEX idx_recipe_template_selection
    ON recipe_template (enabled, dish_type, spicy, cost_tier);
CREATE INDEX idx_recipe_template_ingredient_recipe
    ON recipe_template_ingredient (recipe_id, sort_order);

INSERT INTO recipe_template(id, name, dish_type, spicy, cost_tier) VALUES
    (1, '番茄炒蛋', 'MEAT', 0, 1),
    (2, '白菜炒肉', 'MEAT', 0, 1),
    (3, '香菇滑鸡', 'MEAT', 0, 2),
    (4, '清蒸鲈鱼', 'MEAT', 0, 2),
    (5, '青椒肉丝', 'MEAT', 0, 2),
    (6, '宫保鸡丁', 'MEAT', 1, 2),
    (7, '红烧鸡腿', 'MEAT', 0, 2),
    (8, '清炒白菜', 'VEGETABLE', 0, 1),
    (9, '蒜蓉西兰花', 'VEGETABLE', 0, 1),
    (10, '香菇青菜', 'VEGETABLE', 0, 1),
    (11, '凉拌黄瓜', 'VEGETABLE', 0, 1),
    (12, '酸辣土豆丝', 'VEGETABLE', 1, 1),
    (13, '家常豆腐', 'VEGETABLE', 0, 1);

INSERT INTO recipe_template_ingredient(recipe_id, name, quantity_per_person, unit, pantry_staple, sort_order) VALUES
    (1, '鸡蛋', 50, 'g', 0, 1), (1, '番茄', 120, 'g', 0, 2),
    (1, '食用油', 5, 'ml', 1, 3), (1, '盐', 1, 'g', 1, 4),
    (2, '猪肉', 100, 'g', 0, 1), (2, '白菜', 150, 'g', 0, 2),
    (2, '食用油', 5, 'ml', 1, 3), (2, '生抽', 3, 'ml', 1, 4),
    (3, '鸡胸肉', 120, 'g', 0, 1), (3, '香菇', 50, 'g', 0, 2),
    (3, '食用油', 5, 'ml', 1, 3), (3, '生抽', 3, 'ml', 1, 4),
    (4, '鲈鱼', 150, 'g', 0, 1), (4, '姜', 3, 'g', 1, 2),
    (4, '生抽', 3, 'ml', 1, 3),
    (5, '猪里脊', 100, 'g', 0, 1), (5, '青椒', 80, 'g', 0, 2),
    (5, '食用油', 5, 'ml', 1, 3), (5, '生抽', 3, 'ml', 1, 4),
    (6, '鸡胸肉', 120, 'g', 0, 1), (6, '花生', 25, 'g', 0, 2),
    (6, '辣椒', 8, 'g', 0, 3), (6, '食用油', 5, 'ml', 1, 4),
    (7, '鸡腿肉', 140, 'g', 0, 1), (7, '食用油', 5, 'ml', 1, 2),
    (7, '生抽', 4, 'ml', 1, 3), (7, '糖', 2, 'g', 1, 4),
    (8, '白菜', 180, 'g', 0, 1), (8, '食用油', 5, 'ml', 1, 2),
    (8, '盐', 1, 'g', 1, 3),
    (9, '西兰花', 160, 'g', 0, 1), (9, '蒜', 3, 'g', 1, 2),
    (9, '食用油', 5, 'ml', 1, 3), (9, '盐', 1, 'g', 1, 4),
    (10, '青菜', 160, 'g', 0, 1), (10, '香菇', 50, 'g', 0, 2),
    (10, '食用油', 5, 'ml', 1, 3), (10, '盐', 1, 'g', 1, 4),
    (11, '黄瓜', 180, 'g', 0, 1), (11, '蒜', 3, 'g', 1, 2),
    (11, '醋', 4, 'ml', 1, 3),
    (12, '土豆', 180, 'g', 0, 1), (12, '辣椒', 8, 'g', 0, 2),
    (12, '醋', 4, 'ml', 1, 3), (12, '食用油', 5, 'ml', 1, 4),
    (13, '豆腐', 160, 'g', 0, 1), (13, '番茄', 60, 'g', 0, 2),
    (13, '食用油', 5, 'ml', 1, 3), (13, '生抽', 3, 'ml', 1, 4);
