ALTER TABLE players ADD COLUMN leg_wound REAL NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN arm_wound REAL NOT NULL DEFAULT 0;

INSERT INTO items (name, type, description, stats_json, price) VALUES
  ('Бинт', 'bandage', 'Перевязывает ранения ноги и руки', '{}', 20);
