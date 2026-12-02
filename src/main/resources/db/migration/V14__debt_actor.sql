-- V14 — HIGH-S4: an audit trail needs a "who".
--
-- Every money event of Module 3 (DEBT-01…13) now records the authenticated principal that
-- caused it. The ledger stays append-only (D4): created_by is written once, on INSERT, and is
-- mapped `updatable = false` in DebtLedgerEntry exactly like every other ledger column.
--
-- Rows written before this migration cannot be attributed, so they are backfilled with the
-- literal 'system' — which is also the fallback the application uses for its own
-- context-free writers (the nightly accrual job and the demo seeder).

ALTER TABLE customer_debt_ledger
    ADD COLUMN created_by VARCHAR(50) NOT NULL DEFAULT 'system';

ALTER TABLE debt_payments
    ADD COLUMN created_by VARCHAR(50) NOT NULL DEFAULT 'system';

ALTER TABLE debt_interest_waivers
    ADD COLUMN created_by VARCHAR(50) NOT NULL DEFAULT 'system';

-- Revoking a waiver is a second, separate money decision (D19, forward-only), so it carries
-- its own actor next to the revoked_on / revoked_reason it already stored.
ALTER TABLE debt_interest_waivers
    ADD COLUMN revoked_by VARCHAR(50) NULL;

-- "Everything this user did to the books" has to be answerable without a full scan.
CREATE INDEX idx_ledger_actor ON customer_debt_ledger (created_by, id);
CREATE INDEX idx_pay_actor    ON debt_payments (created_by, id);
