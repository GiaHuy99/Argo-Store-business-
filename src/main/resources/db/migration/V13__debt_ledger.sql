-- DEBT-01…13: customer debt ledger, payments, interest, waivers, write-offs.
-- See .team/contracts.md "Contracts: DEBT-01…13" section B.

-- 1. Drop legacy V1 tables (D15). Order matters: child first, and the
--    debt_payments name is reused below.
DROP TABLE IF EXISTS order_items;
DROP TABLE IF EXISTS orders;
DROP TABLE IF EXISTS debt_payments;

-- 2. Customers: balance caches (D5, D6)
-- An interest-free period must be a decision, not a default (D7)
ALTER TABLE customers
  ALTER COLUMN debt_interest_grace_days SET DEFAULT 0;

ALTER TABLE customers
  ADD COLUMN debt_principal NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN debt_interest  NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN debt_prepaid   NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN overdue_since  DATE NULL,
  ADD CONSTRAINT chk_cust_debt_principal CHECK (debt_principal >= 0),
  ADD CONSTRAINT chk_cust_debt_interest  CHECK (debt_interest  >= 0),
  ADD CONSTRAINT chk_cust_debt_prepaid   CHECK (debt_prepaid   >= 0);
-- Note: "debt_prepaid > 0 implies no debt" (D6) is NOT a SQL CHECK — within one
-- transaction a sale clears the credit before writing the debt, so a cross-column
-- CHECK would fire mid-statement. Enforced in the service + /debt/reconcile.

-- 3. Sales: who bought, how much was received (DEBT-01)
ALTER TABLE sale_transactions
  ADD COLUMN customer_id BIGINT NULL,
  ADD COLUMN amount_paid NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN debt_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN payment_method VARCHAR(20) NULL,
  ADD COLUMN due_date DATE NULL,
  ADD COLUMN prepaid_applied NUMERIC(12,2) NOT NULL DEFAULT 0, -- store credit spent (D17)
  ADD COLUMN credit_override_reason VARCHAR(200) NULL,
  ADD CONSTRAINT fk_sale_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
  ADD CONSTRAINT chk_sale_amount_paid CHECK (amount_paid >= 0),
  ADD CONSTRAINT chk_sale_debt_amount CHECK (debt_amount >= 0),
  ADD CONSTRAINT chk_sale_prepaid CHECK (prepaid_applied >= 0),
  ADD CONSTRAINT chk_sale_payment_method
      CHECK (payment_method IS NULL OR payment_method IN ('CASH','TRANSFER','OTHER'));

-- Backfill: every sale before V13 was a walk-in paid in full (D16)
UPDATE sale_transactions SET amount_paid = total_amount, debt_amount = 0,
       payment_method = 'CASH' WHERE amount_paid = 0;

CREATE INDEX idx_sale_customer ON sale_transactions (customer_id, created_at);

-- 4. Outstanding debt state, one row per origin document (D2, D3)
CREATE TABLE customer_debts (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id         BIGINT NOT NULL,
    origin_type         VARCHAR(20) NOT NULL,   -- SALE | OPENING_BALANCE
    origin_sale_id      BIGINT NULL,            -- set when origin_type = SALE
    principal_amount    NUMERIC(14,2) NOT NULL, -- as created, never changes
    principal_remaining NUMERIC(14,2) NOT NULL,
    interest_accrued    NUMERIC(14,2) NOT NULL DEFAULT 0, -- lifetime total
    interest_remaining  NUMERIC(14,2) NOT NULL DEFAULT 0,
    opened_on           DATE NOT NULL,          -- date the debt arose (DEBT-09)
    due_date            DATE NOT NULL,          -- snapshot (D7)
    grace_days_granted  INT NOT NULL DEFAULT 0,  -- free credit actually given (D7, FIN-03)
    last_accrual_date   DATE NULL,              -- watermark (D8)
    status              VARCHAR(20) NOT NULL DEFAULT 'OPEN', -- OPEN | SETTLED | WRITTEN_OFF
    created_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_debt_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_debt_sale     FOREIGN KEY (origin_sale_id) REFERENCES sale_transactions(id),
    CONSTRAINT chk_debt_origin  CHECK (origin_type IN ('SALE','OPENING_BALANCE')),
    CONSTRAINT chk_debt_status  CHECK (status IN ('OPEN','SETTLED','WRITTEN_OFF')),
    CONSTRAINT chk_debt_amounts CHECK (
        principal_amount > 0 AND principal_remaining >= 0
        AND principal_remaining <= principal_amount
        AND interest_accrued >= 0 AND interest_remaining >= 0
        AND interest_remaining <= interest_accrued),
    CONSTRAINT uq_debt_sale UNIQUE (origin_sale_id)   -- one debt per sale
);
CREATE INDEX idx_debt_fifo    ON customer_debts (customer_id, status, due_date, id);
CREATE INDEX idx_debt_accrual ON customer_debts (status, due_date, last_accrual_date);

-- 5. Append-only ledger (DEBT-02, D4)
CREATE TABLE customer_debt_ledger (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id    BIGINT NOT NULL,
    debt_id        BIGINT NULL,                 -- null for a pure prepayment entry
    entry_type     VARCHAR(20) NOT NULL,
    amount         NUMERIC(14,2) NOT NULL,      -- signed: + increases debt
    balance_after  NUMERIC(14,2) NOT NULL,
    principal_delta NUMERIC(14,2) NOT NULL DEFAULT 0,
    interest_delta  NUMERIC(14,2) NOT NULL DEFAULT 0,
    prepaid_delta   NUMERIC(14,2) NOT NULL DEFAULT 0, -- PREPAID_APPLIED / PAYMENT surplus
    ref_type       VARCHAR(20) NULL,            -- SALE | PAYMENT | RETURN | ADJUSTMENT_DOC
    ref_id         BIGINT NULL,
    rate_applied   NUMERIC(5,2) NULL,           -- INTEREST_ACCRUED only (D7)
    days_accrued   INT NULL,                    -- INTEREST_ACCRUED only (D8)
    occurred_at    TIMESTAMP NOT NULL,
    note           VARCHAR(500) NULL,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ledger_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_ledger_debt     FOREIGN KEY (debt_id) REFERENCES customer_debts(id),
    CONSTRAINT chk_ledger_type CHECK (entry_type IN
        ('OPENING_BALANCE','SALE_DEBT','INTEREST_ACCRUED','PAYMENT','PREPAID_APPLIED',
         'RETURN_CREDIT','PAYMENT_REVERSAL','WRITE_OFF'))
);
CREATE INDEX idx_ledger_customer ON customer_debt_ledger (customer_id, id);
CREATE INDEX idx_ledger_time     ON customer_debt_ledger (customer_id, occurred_at);
CREATE INDEX idx_ledger_ref      ON customer_debt_ledger (ref_type, ref_id);

-- 6. Payment receipts (DEBT-03) — replaces the legacy debt_payments
CREATE TABLE debt_payments (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    payment_ref     VARCHAR(50) NOT NULL UNIQUE,   -- PAY-XXXXXXXX
    customer_id     BIGINT NOT NULL,
    amount          NUMERIC(14,2) NOT NULL,
    interest_paid   NUMERIC(14,2) NOT NULL DEFAULT 0,
    principal_paid  NUMERIC(14,2) NOT NULL DEFAULT 0,
    prepaid_amount  NUMERIC(14,2) NOT NULL DEFAULT 0,
    method          VARCHAR(20) NOT NULL DEFAULT 'CASH',
    paid_on         DATE NOT NULL,
    is_reversal     BOOLEAN NOT NULL DEFAULT FALSE,
    reversal_of_id  BIGINT NULL,
    reversed_by_id  BIGINT NULL,
    note            VARCHAR(500) NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_pay_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_pay_reversal FOREIGN KEY (reversal_of_id) REFERENCES debt_payments(id),
    CONSTRAINT fk_pay_reversed FOREIGN KEY (reversed_by_id) REFERENCES debt_payments(id),
    CONSTRAINT chk_pay_method CHECK (method IN ('CASH','TRANSFER','OTHER')),
    CONSTRAINT chk_pay_amount CHECK (amount > 0),
    CONSTRAINT chk_pay_split  CHECK (interest_paid >= 0 AND principal_paid >= 0
                                     AND prepaid_amount >= 0
                                     AND amount = interest_paid + principal_paid + prepaid_amount)
);
CREATE INDEX idx_pay_customer ON debt_payments (customer_id, paid_on, id);

-- 6b. Interest waivers (DEBT-13, D19)
CREATE TABLE debt_interest_waivers (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    scope           VARCHAR(20) NOT NULL,       -- DEBT | CUSTOMER | ALL
    customer_id     BIGINT NULL,                -- required for DEBT and CUSTOMER
    debt_id         BIGINT NULL,                -- required for DEBT
    from_date       DATE NOT NULL,
    to_date         DATE NOT NULL,
    reason          VARCHAR(500) NOT NULL,      -- mandatory, no exceptions
    interest_forgone NUMERIC(14,2) NOT NULL DEFAULT 0, -- accumulated by the job
    write_off_id    BIGINT NULL,                -- the WRITE_OFF entry, when backdated
    revoked_on      DATE NULL,
    revoked_reason  VARCHAR(500) NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_waiver_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_waiver_debt     FOREIGN KEY (debt_id) REFERENCES customer_debts(id),
    CONSTRAINT fk_waiver_writeoff FOREIGN KEY (write_off_id) REFERENCES customer_debt_ledger(id),
    CONSTRAINT chk_waiver_scope CHECK (scope IN ('DEBT','CUSTOMER','ALL')),
    CONSTRAINT chk_waiver_range CHECK (to_date >= from_date),
    CONSTRAINT chk_waiver_target CHECK (
        (scope = 'DEBT'     AND debt_id IS NOT NULL AND customer_id IS NOT NULL)
     OR (scope = 'CUSTOMER' AND debt_id IS NULL     AND customer_id IS NOT NULL)
     OR (scope = 'ALL'      AND debt_id IS NULL     AND customer_id IS NULL))
);
CREATE INDEX idx_waiver_lookup ON debt_interest_waivers (scope, customer_id, debt_id, from_date);

-- 7. What each payment did to each debt — the basis of reversal (D11)
CREATE TABLE debt_payment_allocations (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    payment_id     BIGINT NOT NULL,
    debt_id        BIGINT NOT NULL,
    interest_paid  NUMERIC(14,2) NOT NULL DEFAULT 0,
    principal_paid NUMERIC(14,2) NOT NULL DEFAULT 0,
    CONSTRAINT fk_alloc_payment FOREIGN KEY (payment_id) REFERENCES debt_payments(id),
    CONSTRAINT fk_alloc_debt    FOREIGN KEY (debt_id) REFERENCES customer_debts(id),
    CONSTRAINT chk_alloc_amounts CHECK (interest_paid >= 0 AND principal_paid >= 0
                                        AND interest_paid + principal_paid > 0),
    CONSTRAINT uq_alloc UNIQUE (payment_id, debt_id)
);
CREATE INDEX idx_alloc_debt ON debt_payment_allocations (debt_id);
