-- Каталог оружия и надетое снаряжение по экземплярам.
-- Характеристики вида оружия лежат в weapons; прочность и заряд — у экземпляра inventory.

CREATE TABLE weapons (
    item_id BIGINT PRIMARY KEY REFERENCES items(id),
    kind VARCHAR(32) NOT NULL,
    weight_g INT NOT NULL CHECK (weight_g > 0),
    length_mm INT NOT NULL CHECK (length_mm > 0),
    damage INT NOT NULL CHECK (damage >= 0),
    can_block BOOLEAN NOT NULL,
    model_key VARCHAR(64) NOT NULL,
    part_b_x_mm INT NOT NULL DEFAULT 0,
    part_b_y_mm INT NOT NULL DEFAULT 0,
    part_c_x_mm INT NOT NULL DEFAULT 0,
    part_c_y_mm INT NOT NULL DEFAULT 0,
    zone_radius_mm INT NOT NULL CHECK (zone_radius_mm > 0)
);

-- Предмет лат заменяется периодичным кожаным жилетом на месте: id, владельцы и прочность в inventory сохраняются.
UPDATE items SET name = 'Кожаный жилет', type = 'leather_vest', description = 'Плотный кожаный жилет', stats_json = '{"defense":0}'
WHERE type = 'armor';

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Кухонный нож Н2', 'knife', 'Короткий нож для кухни и тесных переулков', '{}', 40
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'knife');

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Одноручный топор Т1', 'axe', 'Тяжёлый кованый топорик с ясеневой рукоятью', '{}', 90
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'axe');

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Кинжал К3', 'dagger', 'Простой клинок без инкрустаций', '{}', 120
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'dagger');

INSERT INTO items (name, type, description, stats_json, price)
SELECT 'Кремнёвый пистолет', 'pistol', 'Личный пистолет героя; заряд хранится на экземпляре', '{}', 250
WHERE NOT EXISTS (SELECT 1 FROM items WHERE type = 'pistol');

INSERT INTO weapons (item_id, kind, weight_g, length_mm, damage, can_block, model_key,
    part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm)
SELECT i.id, 'sword', 1200, 895, 25, TRUE, 'builtin:sword', 0, 120, 0, 895, 100 FROM items i
WHERE i.type = 'sword' AND NOT EXISTS (SELECT 1 FROM weapons w WHERE w.item_id = i.id);

INSERT INTO weapons (item_id, kind, weight_g, length_mm, damage, can_block, model_key,
    part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm)
SELECT i.id, 'knife', 200, 310, 8, FALSE, 'H2', 0, 54, 0, 251, 40 FROM items i
WHERE i.type = 'knife' AND NOT EXISTS (SELECT 1 FROM weapons w WHERE w.item_id = i.id);

INSERT INTO weapons (item_id, kind, weight_g, length_mm, damage, can_block, model_key,
    part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm)
SELECT i.id, 'axe', 900, 350, 28, TRUE, 'T1', 85, 175, 120, 295, 45 FROM items i
WHERE i.type = 'axe' AND NOT EXISTS (SELECT 1 FROM weapons w WHERE w.item_id = i.id);

INSERT INTO weapons (item_id, kind, weight_g, length_mm, damage, can_block, model_key,
    part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm)
SELECT i.id, 'dagger', 400, 344, 15, TRUE, 'K3', 0, 63, 0, 276, 50 FROM items i
WHERE i.type = 'dagger' AND NOT EXISTS (SELECT 1 FROM weapons w WHERE w.item_id = i.id);

INSERT INTO weapons (item_id, kind, weight_g, length_mm, damage, can_block, model_key,
    part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm)
SELECT i.id, 'pistol', 900, 320, 0, FALSE, 'builtin:pistol', 0, 0, 0, 200, 10 FROM items i
WHERE i.type = 'pistol' AND NOT EXISTS (SELECT 1 FROM weapons w WHERE w.item_id = i.id);

ALTER TABLE inventory ADD COLUMN loaded BOOLEAN;
ALTER TABLE inventory ADD CONSTRAINT uq_inventory_player_id UNIQUE (player_id, id);

CREATE TABLE player_equipment (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    melee_id BIGINT,
    pistol_id BIGINT,
    head_id BIGINT,
    shoulders_id BIGINT,
    padding_id BIGINT,
    chest_id BIGINT,
    wrists_id BIGINT,
    hands_id BIGINT,
    legs_id BIGINT,
    shins_id BIGINT,
    feet_id BIGINT,
    wardrobe INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_pe_melee_owner FOREIGN KEY (player_id, melee_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_pistol_owner FOREIGN KEY (player_id, pistol_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_head_owner FOREIGN KEY (player_id, head_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_shoulders_owner FOREIGN KEY (player_id, shoulders_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_padding_owner FOREIGN KEY (player_id, padding_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_chest_owner FOREIGN KEY (player_id, chest_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_wrists_owner FOREIGN KEY (player_id, wrists_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_hands_owner FOREIGN KEY (player_id, hands_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_legs_owner FOREIGN KEY (player_id, legs_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_shins_owner FOREIGN KEY (player_id, shins_id) REFERENCES inventory(player_id, id),
    CONSTRAINT fk_pe_feet_owner FOREIGN KEY (player_id, feet_id) REFERENCES inventory(player_id, id)
);

-- Селектор 1 (ламы) переводится в DAILY (0) без изменения битовых флагов снятых вещей DAILY (shift 2) и STEALTH (shift 20).
INSERT INTO player_equipment (player_id, wardrobe)
SELECT id, CASE WHEN MOD(wardrobe, 4) = 1 THEN wardrobe - MOD(wardrobe, 4) ELSE wardrobe END
FROM players;

-- Отдельные экземпляры прежнего личного меча и пистолета: запасные вещи рюкзака не расходуются и не дублируются.
INSERT INTO inventory (player_id, item_id, quantity, slot, durability, loaded)
SELECT p.id, i.id, 1, -1, p.sword_durability, NULL
FROM players p JOIN items i ON i.type = 'sword'
WHERE NOT EXISTS (SELECT 1 FROM inventory v WHERE v.player_id = p.id AND v.slot = -1);

INSERT INTO inventory (player_id, item_id, quantity, slot, durability, loaded)
SELECT p.id, i.id, 1, -2, p.pistol_durability, p.pistol_loaded
FROM players p JOIN items i ON i.type = 'pistol'
WHERE NOT EXISTS (SELECT 1 FROM inventory v WHERE v.player_id = p.id AND v.slot = -2);

UPDATE player_equipment pe SET melee_id = (SELECT MIN(v.id) FROM inventory v WHERE v.player_id = pe.player_id AND v.slot = -1);
UPDATE player_equipment pe SET pistol_id = (SELECT MIN(v.id) FROM inventory v WHERE v.player_id = pe.player_id AND v.slot = -2);
UPDATE inventory SET slot = NULL WHERE slot IN (-1, -2);

DELETE FROM static_images WHERE image_key IN ('inventory-armor', 'item-armor');
