-- Положение игрока: сохраняется между сессиями, чтобы входить там, где вышел
ALTER TABLE players ADD COLUMN x FLOAT NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN y FLOAT NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN z FLOAT NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN yaw FLOAT NOT NULL DEFAULT 0;
