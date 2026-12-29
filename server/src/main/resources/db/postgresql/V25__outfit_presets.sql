-- Пресеты одежды по явным слотам вместо битовой маски wardrobe.
-- Каждый комплект (DAILY/STEALTH) — своя строка с 9 именованными BOOLEAN-полями вместимости слотов.
CREATE TABLE player_outfit_preset (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    outfit VARCHAR(16) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT FALSE,
    head_worn BOOLEAN NOT NULL DEFAULT TRUE,
    shoulders_worn BOOLEAN NOT NULL DEFAULT TRUE,
    padding_worn BOOLEAN NOT NULL DEFAULT TRUE,
    chest_worn BOOLEAN NOT NULL DEFAULT TRUE,
    wrists_worn BOOLEAN NOT NULL DEFAULT TRUE,
    hands_worn BOOLEAN NOT NULL DEFAULT TRUE,
    legs_worn BOOLEAN NOT NULL DEFAULT TRUE,
    shins_worn BOOLEAN NOT NULL DEFAULT TRUE,
    feet_worn BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (player_id, outfit)
);

INSERT INTO player_outfit_preset (player_id, outfit, is_active, head_worn, shoulders_worn, padding_worn, chest_worn, wrists_worn, hands_worn, legs_worn, shins_worn, feet_worn)
SELECT pe.player_id, 'DAILY', (MOD(pe.wardrobe, 4) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 4) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 8) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 16) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 32) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 64) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 128) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 256) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 512) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 1024) AS INTEGER), 2) = 0) FROM player_equipment pe;

INSERT INTO player_outfit_preset (player_id, outfit, is_active, head_worn, shoulders_worn, padding_worn, chest_worn, wrists_worn, hands_worn, legs_worn, shins_worn, feet_worn)
SELECT pe.player_id, 'STEALTH', (MOD(pe.wardrobe, 4) = 2), (MOD(CAST(FLOOR(pe.wardrobe / 1048576) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 2097152) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 4194304) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 8388608) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 16777216) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 33554432) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 67108864) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 134217728) AS INTEGER), 2) = 0), (MOD(CAST(FLOOR(pe.wardrobe / 268435456) AS INTEGER), 2) = 0) FROM player_equipment pe;

ALTER TABLE player_equipment DROP COLUMN wardrobe;
