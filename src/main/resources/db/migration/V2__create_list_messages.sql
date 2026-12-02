CREATE TABLE list_messages (
    chat_id BIGINT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('buy', 'plan')),
    message_id INTEGER NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (chat_id, kind)
);
