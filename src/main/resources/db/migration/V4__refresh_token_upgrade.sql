-- Rename token -> token_hash, shrink to 64 chars (HMAC-SHA-256 hex), add fingerprint_algorithm
ALTER TABLE refresh_tokens
  CHANGE COLUMN token token_hash VARCHAR(64) NOT NULL,
  ADD COLUMN fingerprint_algorithm VARCHAR(16) NULL AFTER token_hash;

-- Existing hashes are legacy SHA-256
UPDATE refresh_tokens SET fingerprint_algorithm = 'SHA256';

-- Remove the old revoked+created_at columns that the new logic does not use
ALTER TABLE refresh_tokens
  DROP COLUMN revoked,
  DROP COLUMN created_at;

-- Add unique constraint on user_id (OneToOne)
ALTER TABLE refresh_tokens ADD UNIQUE KEY uq_rt_user_id (user_id);

-- Add unique index on token_hash
ALTER TABLE refresh_tokens ADD UNIQUE KEY idx_rt_token_hash (token_hash);
