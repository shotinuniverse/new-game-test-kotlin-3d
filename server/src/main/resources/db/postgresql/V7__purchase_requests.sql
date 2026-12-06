-- Ключ повторной покупки: тот же BUY не списывает золото второй раз.
CREATE TABLE purchase_requests (
    player_id BIGINT NOT NULL,
    request_key VARCHAR(64) NOT NULL,
    item_id BIGINT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (player_id, request_key),
    CONSTRAINT fk_purchase_player FOREIGN KEY (player_id) REFERENCES players(id) ON DELETE CASCADE
);