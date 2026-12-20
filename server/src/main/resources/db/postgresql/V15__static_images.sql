CREATE TABLE static_images (
    image_key VARCHAR(128) PRIMARY KEY,
    content_type VARCHAR(100) NOT NULL,
    image_data BYTEA NOT NULL
);
