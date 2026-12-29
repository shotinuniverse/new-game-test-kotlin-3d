-- Завершение декомпозиции: удаление прежних игровых колонок из players.
-- Все читатели и писатели уже работают только с таблицами компонентов и пресетов.
ALTER TABLE players DROP COLUMN last_login;
ALTER TABLE players DROP COLUMN gold;
ALTER TABLE players DROP COLUMN xp;
ALTER TABLE players DROP COLUMN level;
ALTER TABLE players DROP COLUMN hp;
ALTER TABLE players DROP COLUMN x;
ALTER TABLE players DROP COLUMN y;
ALTER TABLE players DROP COLUMN z;
ALTER TABLE players DROP COLUMN yaw;
ALTER TABLE players DROP COLUMN session_token;
ALTER TABLE players DROP COLUMN learned_skills;
ALTER TABLE players DROP COLUMN quest_step;
ALTER TABLE players DROP COLUMN quest_count;
ALTER TABLE players DROP COLUMN wardrobe;
ALTER TABLE players DROP COLUMN laboratory;
ALTER TABLE players DROP COLUMN bell_quest;
ALTER TABLE players DROP COLUMN pistol_loaded;
ALTER TABLE players DROP COLUMN leg_wound;
ALTER TABLE players DROP COLUMN arm_wound;
ALTER TABLE players DROP COLUMN leg_bleed;
ALTER TABLE players DROP COLUMN arm_bleed;
ALTER TABLE players DROP COLUMN leg_bleed_rate;
ALTER TABLE players DROP COLUMN arm_bleed_rate;
ALTER TABLE players DROP COLUMN sword_durability;
ALTER TABLE players DROP COLUMN pistol_durability;
ALTER TABLE players DROP COLUMN session_expires_at;
