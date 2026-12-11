CREATE TABLE IF NOT EXISTS kepware_failover_raw (
    id BIGSERIAL PRIMARY KEY,
    tag_name VARCHAR(512) NOT NULL,
    tag_value VARCHAR(255) NOT NULL,
    quality INTEGER,
    source_ts TIMESTAMPTZ NOT NULL,
    synced BOOLEAN NOT NULL DEFAULT FALSE,
    inserted_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_failover_unsynced
    ON kepware_failover_raw (source_ts)
    WHERE synced = false;

CREATE TABLE IF NOT EXISTS processed_telemetry (
    id BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    ingest_source VARCHAR(30) NOT NULL,
    full_tag_path VARCHAR(512) NOT NULL,
    tag_value VARCHAR(255) NOT NULL,
    quality INTEGER,
    source_ts TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE processed_telemetry
    ADD COLUMN IF NOT EXISTS quality INTEGER;

CREATE INDEX IF NOT EXISTS idx_processed_telemetry_tag_ts
    ON processed_telemetry (full_tag_path, source_ts DESC);

CREATE TABLE IF NOT EXISTS telemetry_dlq (
    id BIGSERIAL PRIMARY KEY,
    source_path VARCHAR(30) NOT NULL,
    topic VARCHAR(255),
    raw_payload TEXT NOT NULL,
    error_message TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_telemetry_dlq_created_at
    ON telemetry_dlq (created_at DESC);
