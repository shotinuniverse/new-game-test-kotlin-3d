-- Keep the new weapons available to the existing item-backed shop catalog.
INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Кухонный нож Н2', 'knife', 'Кухонный нож Н2', '{}', 2
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'knife');

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Одноручный топор Т1', 'axe', 'Одноручный хозяйственный топор Т1', '{}', 5
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'axe');

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Кинжал К3', 'dagger', 'Простой железный кинжал К3', '{}', 10
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'dagger');

UPDATE items
SET price = CASE type
    WHEN 'knife' THEN 2
    WHEN 'axe' THEN 5
    WHEN 'dagger' THEN 10
END
WHERE type IN ('knife', 'axe', 'dagger');
