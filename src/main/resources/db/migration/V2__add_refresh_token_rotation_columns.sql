-- =====================================================
-- V2: Support refresh token rotation and reuse detection
-- =====================================================
ALTER TABLE refresh_tokens
  ADD COLUMN family_id uuid NOT NULL DEFAULT uuidv7(),
  ADD COLUMN replaced_by_id uuid;

ALTER TABLE refresh_tokens
  ADD CONSTRAINT fk_refresh_tokens_replaced_by
    FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens (id) ON DELETE SET NULL;

CREATE INDEX idx_refresh_tokens_family_id ON refresh_tokens (family_id);
