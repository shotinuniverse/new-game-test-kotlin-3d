-- Каталог лавки: цена товара и четыре тестовых предмета.
-- Эффекты каждого типа знает game.shared.GameItems; stats_json — та же раскладка для справки.
ALTER TABLE items ADD COLUMN price INT NOT NULL DEFAULT 0;

INSERT INTO items (name, type, description, stats_json, price) VALUES
  ('Броня',          'armor',  'Крепкая броня',       '{"defense":5}',                     100),
  ('Меч',            'sword',  'Острый меч',          '{"damage":10}',                     150),
  ('Зелье здоровья', 'potion', 'Лечит 50 здоровья',   '{"heal":50}',                        50),
  ('Кольцо',         'ring',   'Немного всего',       '{"defense":2,"damage":3,"hp":20}',  200);
