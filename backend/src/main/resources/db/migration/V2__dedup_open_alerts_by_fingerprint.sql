WITH ranked AS (
    SELECT id,
           ROW_NUMBER() OVER (PARTITION BY source_id, fingerprint ORDER BY starts_at ASC, id ASC) AS rn
    FROM alerts
    WHERE state IN ('ACTIVE', 'SUPPRESSED')
)
UPDATE alerts
SET state = 'RESOLVED',
    resolved_at = COALESCE(resolved_at, last_seen_at)
WHERE id IN (SELECT id FROM ranked WHERE rn > 1);

CREATE UNIQUE INDEX IF NOT EXISTS uq_alerts_open_source_fp
    ON alerts (source_id, fingerprint)
    WHERE state IN ('ACTIVE', 'SUPPRESSED');
