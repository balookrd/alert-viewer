CREATE TABLE alerts (
    id BIGSERIAL PRIMARY KEY,
    source_id VARCHAR(64) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    alert_name TEXT NOT NULL,
    severity TEXT NOT NULL DEFAULT 'unknown',
    env TEXT,
    alert_group TEXT,
    state VARCHAR(16) NOT NULL,
    silenced_by JSONB NOT NULL DEFAULT '[]'::jsonb,
    inhibited_by JSONB NOT NULL DEFAULT '[]'::jsonb,
    labels JSONB NOT NULL,
    annotations JSONB NOT NULL DEFAULT '{}'::jsonb,
    generator_url TEXT,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ,
    source_updated_at TIMESTAMPTZ,
    last_seen_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ,
    search_vector TSVECTOR GENERATED ALWAYS AS (
        to_tsvector(
            'simple',
            coalesce(alert_name, '') || ' ' ||
            coalesce(env, '') || ' ' ||
            coalesce(alert_group, '') || ' ' ||
            coalesce(labels::text, '') || ' ' ||
            coalesce(annotations::text, '')
        )
    ) STORED,
    CONSTRAINT uq_alerts_source_fp_starts UNIQUE (source_id, fingerprint, starts_at)
);

CREATE INDEX idx_alerts_open
    ON alerts (state, severity, starts_at DESC)
    WHERE state IN ('ACTIVE', 'SUPPRESSED');

CREATE INDEX idx_alerts_archive_starts_at
    ON alerts (starts_at DESC, id DESC);

CREATE INDEX idx_alerts_labels_gin
    ON alerts USING GIN (labels jsonb_path_ops);

CREATE INDEX idx_alerts_search_gin
    ON alerts USING GIN (search_vector);
