CREATE TABLE IF NOT EXISTS entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kind TEXT NOT NULL CHECK (kind IN ('buy', 'plan')),
    title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 500),
    priority INTEGER NOT NULL CHECK (priority BETWEEN 1 AND 3),
    done INTEGER NOT NULL DEFAULT 0 CHECK (done IN (0, 1)),
    author_id INTEGER NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    done_at TEXT
);
CREATE INDEX IF NOT EXISTS entries_open_idx ON entries (kind, done, priority, id);
CREATE TABLE IF NOT EXISTS list_messages (
    chat_id INTEGER NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('buy', 'plan')),
    message_id INTEGER NOT NULL,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (chat_id, kind)
);


-- One editable interface message per Telegram chat.
CREATE TABLE IF NOT EXISTS active_messages (
    chat_id INTEGER PRIMARY KEY,
    message_id INTEGER NOT NULL,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
