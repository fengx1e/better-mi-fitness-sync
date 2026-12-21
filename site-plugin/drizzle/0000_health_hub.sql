CREATE TABLE hub_state (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    owner_hash TEXT,
    key_hash TEXT,
    health_snapshot_id TEXT,
    health_exported_at INTEGER,
    health_received_at INTEGER,
    health_days INTEGER NOT NULL DEFAULT 0,
    gangji_snapshot_id TEXT,
    gangji_exported_at INTEGER,
    gangji_received_at INTEGER,
    gangji_workouts INTEGER NOT NULL DEFAULT 0
);
--> statement-breakpoint
INSERT INTO hub_state (id) VALUES (1);
--> statement-breakpoint
CREATE TABLE hub_chunks (
    kind TEXT NOT NULL CHECK (kind IN ('health', 'gangji')),
    snapshot_id TEXT NOT NULL,
    part INTEGER NOT NULL,
    gzip_bytes BLOB NOT NULL,
    PRIMARY KEY (kind, snapshot_id, part)
) WITHOUT ROWID;
