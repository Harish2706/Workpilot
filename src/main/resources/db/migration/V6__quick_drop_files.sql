ALTER TABLE protected_text_drops
    ADD COLUMN drop_kind VARCHAR(16) NOT NULL DEFAULT 'TEXT',
    ADD COLUMN compressed BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX idx_drops_expires_reads ON protected_text_drops (expires_at, max_reads, read_count);
