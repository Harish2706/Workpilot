-- WorkPilot V10: Strictly additive upgrade to wp-ops-stats analytics & reviews.
-- Zero drops, zero truncates, zero rewrites of existing historical records.

-- 1. Idempotent backup snapshots of existing V9 analytics tables before schema additions.
CREATE TABLE IF NOT EXISTS pageview_events_backup_v9 AS
    SELECT * FROM pageview_events WITH NO DATA;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pageview_events_backup_v9 LIMIT 1)
       AND EXISTS (SELECT 1 FROM pageview_events LIMIT 1) THEN
        INSERT INTO pageview_events_backup_v9 SELECT * FROM pageview_events;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS daily_page_stats_backup_v9 AS
    SELECT * FROM daily_page_stats WITH NO DATA;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM daily_page_stats_backup_v9 LIMIT 1)
       AND EXISTS (SELECT 1 FROM daily_page_stats LIMIT 1) THEN
        INSERT INTO daily_page_stats_backup_v9 SELECT * FROM daily_page_stats;
    END IF;
END $$;

-- 2. Nullable additive columns on pageview_events (historical rows remain untouched).
ALTER TABLE pageview_events
    ADD COLUMN IF NOT EXISTS stable_visitor_hash CHAR(64) NULL;

ALTER TABLE pageview_events
    ADD COLUMN IF NOT EXISTS session_id VARCHAR(64) NULL;

CREATE INDEX IF NOT EXISTS idx_pageview_stable_visitor ON pageview_events (stable_visitor_hash);
CREATE INDEX IF NOT EXISTS idx_pageview_session_id ON pageview_events (session_id);

-- 3. New table for lightweight session duration & returning-user tracking.
CREATE TABLE IF NOT EXISTS analytics_sessions (
    session_id          VARCHAR(64)              PRIMARY KEY,
    day                 DATE                     NOT NULL,
    stable_visitor_hash CHAR(64)                 NOT NULL,
    entry_path          VARCHAR(120)             NOT NULL DEFAULT '/',
    duration_seconds    INT                      NOT NULL DEFAULT 0,
    started_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    last_seen_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_analytics_sessions_day ON analytics_sessions (day);
CREATE INDEX IF NOT EXISTS idx_analytics_sessions_visitor ON analytics_sessions (stable_visitor_hash);

-- 4. Soft-archive support on existing feedback/reviews table (preserves all rows).
ALTER TABLE feedback
    ADD COLUMN IF NOT EXISTS archived BOOLEAN NOT NULL DEFAULT FALSE;
