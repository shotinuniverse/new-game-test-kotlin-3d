-- Сессии входа: лаунчер и клиент подписывают токеном каждую игровую команду,
-- а сервер по нему находит игрока. В строке хранится хэш токена, не сам токен.
CREATE TABLE sessions (
    token_hash VARCHAR(64) PRIMARY KEY,
    player_id BIGINT NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_sessions_player FOREIGN KEY (player_id) REFERENCES players(id) ON DELETE CASCADE
);
