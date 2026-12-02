CREATE TABLE IF NOT EXISTS entries (
    id BIGSERIAL PRIMARY KEY,
    kind TEXT NOT NULL CHECK (kind IN ('buy', 'plan')),
    title TEXT NOT NULL CHECK (char_length(title) BETWEEN 1 AND 500),
    priority SMALLINT NOT NULL CHECK (priority BETWEEN 1 AND 3),
    done BOOLEAN NOT NULL DEFAULT FALSE,
    author_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    done_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS entries_open_idx
    ON entries (kind, done, priority, id);
