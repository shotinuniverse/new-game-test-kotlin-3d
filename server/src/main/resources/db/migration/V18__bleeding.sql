ALTER TABLE players ADD COLUMN leg_bleed REAL NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN arm_bleed REAL NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN leg_bleed_rate REAL NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN arm_bleed_rate REAL NOT NULL DEFAULT 0;

UPDATE items SET description = 'Перевязывает ранения и останавливает кровь' WHERE type = 'bandage';
