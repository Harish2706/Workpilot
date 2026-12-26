-- WorkPilot V9: Privacy-first, owner-only first-party analytics.
-- Never stores raw IP addresses or query strings (Quick Drop codes are stripped).

CREATE TABLE IF NOT EXISTS pageview_events (
    id            BIGSERIAL                PRIMARY KEY,
    day           DATE                     NOT NULL,
    path          VARCHAR(120)             NOT NULL,
    referrer_host VARCHAR(120)             NULL,
    visitor_hash  CHAR(64)                 NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_pageview_day_visitor ON pageview_events (day, visitor_hash);
CREATE INDEX IF NOT EXISTS idx_pageview_day_path ON pageview_events (day, path);

CREATE TABLE IF NOT EXISTS daily_page_stats (
    day             DATE         NOT NULL,
    path            VARCHAR(120) NOT NULL,
    pageviews       BIGINT       NOT NULL DEFAULT 0,
    unique_visitors BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (day, path)
);
