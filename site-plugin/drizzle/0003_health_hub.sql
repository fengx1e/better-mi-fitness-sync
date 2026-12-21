-- Migration 0003: Mi Fitness Health Hub storage tables alongside Gangji 0.6.0 (0000..0002).
-- Shares gangji_state.owner_hash and gangji_state.key_hash so one upload key serves both apps.
CREATE TABLE IF NOT EXISTS hub_health_state (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    snapshot_id TEXT,
    exported_at INTEGER,
    received_at INTEGER,
    days_count INTEGER NOT NULL DEFAULT 0
);
--> statement-breakpoint
INSERT OR IGNORE INTO hub_health_state (id) VALUES (1);
--> statement-breakpoint
CREATE TABLE IF NOT EXISTS hub_health_chunks (
    snapshot_id TEXT NOT NULL,
    part INTEGER NOT NULL,
    gzip_bytes BLOB NOT NULL,
    PRIMARY KEY (snapshot_id, part)
) WITHOUT ROWID;
