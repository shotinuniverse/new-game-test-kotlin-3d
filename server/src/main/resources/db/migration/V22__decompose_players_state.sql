-- Декомпозиция состояния игрока: одна строка компонента на игрока (player_id = PK и FK).
-- Старые колонки players намеренно сохраняются до завершающей миграции очистки (окно отката).

CREATE TABLE player_session (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    session_token VARCHAR(64),
    session_expires_at TIMESTAMP WITH TIME ZONE,
    last_login TIMESTAMP
);
CREATE INDEX idx_player_session_token ON player_session(session_token);

CREATE TABLE player_position (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    x FLOAT NOT NULL DEFAULT 0,
    y FLOAT NOT NULL DEFAULT 0,
    z FLOAT NOT NULL DEFAULT 0,
    yaw FLOAT NOT NULL DEFAULT 0
);

CREATE TABLE player_vitals (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    hp INT NOT NULL DEFAULT 100
);

CREATE TABLE player_wounds (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    leg_wound FLOAT NOT NULL DEFAULT 0,
    arm_wound FLOAT NOT NULL DEFAULT 0,
    leg_bleed FLOAT NOT NULL DEFAULT 0,
    arm_bleed FLOAT NOT NULL DEFAULT 0,
    leg_bleed_rate FLOAT NOT NULL DEFAULT 0,
    arm_bleed_rate FLOAT NOT NULL DEFAULT 0
);

CREATE TABLE player_wallet (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    gold INT NOT NULL DEFAULT 0
);

CREATE TABLE player_progress (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    level INT NOT NULL DEFAULT 1,
    xp INT NOT NULL DEFAULT 0,
    learned_skills INT NOT NULL DEFAULT 0
);

CREATE TABLE player_quest_state (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    quest_step INT NOT NULL DEFAULT 0,
    quest_count INT NOT NULL DEFAULT 0,
    bell_quest INT NOT NULL DEFAULT 0,
    laboratory INT NOT NULL DEFAULT 0
);

INSERT INTO player_session (player_id, session_token, session_expires_at, last_login)
SELECT id, session_token, session_expires_at, last_login FROM players;

INSERT INTO player_position (player_id, x, y, z, yaw)
SELECT id, x, y, z, yaw FROM players;

INSERT INTO player_vitals (player_id, hp) SELECT id, hp FROM players;

INSERT INTO player_wounds (player_id, leg_wound, arm_wound, leg_bleed, arm_bleed, leg_bleed_rate, arm_bleed_rate)
SELECT id, leg_wound, arm_wound, leg_bleed, arm_bleed, leg_bleed_rate, arm_bleed_rate FROM players;

INSERT INTO player_wallet (player_id, gold) SELECT id, gold FROM players;

INSERT INTO player_progress (player_id, level, xp, learned_skills)
SELECT id, level, xp, learned_skills FROM players;

INSERT INTO player_quest_state (player_id, quest_step, quest_count, bell_quest, laboratory)
SELECT id, quest_step, quest_count, bell_quest, laboratory FROM players;
