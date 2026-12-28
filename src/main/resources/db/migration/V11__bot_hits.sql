-- WorkPilot V11: Separate bot/preview hit counter (keeps human analytics untouched).
CREATE TABLE IF NOT EXISTS daily_bot_hits (
    day   DATE   PRIMARY KEY,
    hits  BIGINT NOT NULL DEFAULT 0
);
