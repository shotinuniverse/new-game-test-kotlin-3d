ALTER TABLE players ADD COLUMN pistol_loaded BOOLEAN NOT NULL DEFAULT TRUE;

INSERT INTO items (name, type, description, stats_json, price) VALUES
  ('Пуля для пистолета', 'pistol_ammo', 'Один выстрел из кремневого пистолета', '{}', 5);
