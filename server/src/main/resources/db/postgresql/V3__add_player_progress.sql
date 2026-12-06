-- Прогресс игрока: сохраняется между сессиями (золото, опыт, уровень, здоровье)
ALTER TABLE players ADD COLUMN gold INT NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN xp INT NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN level INT NOT NULL DEFAULT 1;
ALTER TABLE players ADD COLUMN hp INT NOT NULL DEFAULT 100;
