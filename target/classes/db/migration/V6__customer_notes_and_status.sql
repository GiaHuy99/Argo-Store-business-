-- V6: Add customer notes (free-form text) and soft-deactivation flag
ALTER TABLE customers
    ADD COLUMN notes     TEXT    NULL,
    ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
