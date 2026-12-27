ALTER TABLE players ADD COLUMN session_expires_at TIMESTAMP WITH TIME ZONE;
UPDATE players SET session_expires_at = CURRENT_TIMESTAMP + INTERVAL '1' DAY WHERE session_token IS NOT NULL;
