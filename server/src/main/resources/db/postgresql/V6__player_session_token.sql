-- Секрет сессии: JOIN по id без этого значения персонажа не открывает
ALTER TABLE players ADD COLUMN session_token VARCHAR(64) NULL;
