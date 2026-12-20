CREATE TABLE world_objects (
    id BIGINT PRIMARY KEY,
    is_open BOOLEAN NOT NULL DEFAULT FALSE
);

INSERT INTO world_objects (id, is_open) VALUES (1001, FALSE);
