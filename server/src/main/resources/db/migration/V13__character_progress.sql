ALTER TABLE players ADD COLUMN character_progress VARCHAR(256) NOT NULL DEFAULT '-';

INSERT INTO items (name, type, description, stats_json, price) VALUES
  ('Наставление о строении замков', 'book_locks', 'Опыт взлома замков', '{}', 60),
  ('Записки полкового берейтора', 'book_horses', 'Опыт верховой езды', '{}', 60),
  ('О свойствах горьких настоев', 'book_infusions', 'Опыт зельеварения', '{}', 60);
