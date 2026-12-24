-- WorkPilot V8: Strictly private, anonymous Suggestions / Comments box.
-- Named V8 because V5-V7 already exist in this repository.

CREATE TABLE IF NOT EXISTS feedback (
    id         BIGSERIAL                PRIMARY KEY,
    rating     INT                      NULL CHECK (rating IS NULL OR (rating >= 1 AND rating <= 5)),
    message    VARCHAR(1000)            NOT NULL,
    page_url   VARCHAR(255)             NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_feedback_created_at ON feedback (created_at DESC);
