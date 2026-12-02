-- NOTIF-01/02: configurable debt alerts pushed to Telegram.
--
-- Two rule kinds, both editable from the web UI so a shop can change a threshold without a
-- rebuild (the same reason DebtLimitsProperties exists, but these change far more often):
--   CREDIT_LIMIT    — fires off each customer's own customers.credit_limit
--   ABSOLUTE_AMOUNT — fires off one fixed VND amount for every customer
-- threshold_percent lets a rule warn early ("80% of the limit") instead of only at the ceiling.

CREATE TABLE debt_alert_rules (
  id                BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  name              VARCHAR(100) NOT NULL,
  rule_type         VARCHAR(20)  NOT NULL,
  threshold_amount  NUMERIC(14,2)    NULL,
  threshold_percent INT              NULL,
  enabled           BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT uk_debt_alert_rule_name UNIQUE (name),
  CONSTRAINT chk_dar_type CHECK (rule_type IN ('CREDIT_LIMIT', 'ABSOLUTE_AMOUNT')),
  -- An ABSOLUTE_AMOUNT rule is meaningless without its amount, and a CREDIT_LIMIT rule
  -- reads the per-customer limit instead, so carrying one here would be a second source of truth.
  CONSTRAINT chk_dar_amount CHECK (
      (rule_type = 'ABSOLUTE_AMOUNT' AND threshold_amount IS NOT NULL AND threshold_amount > 0)
   OR (rule_type = 'CREDIT_LIMIT'    AND threshold_amount IS NULL)),
  CONSTRAINT chk_dar_percent CHECK (threshold_percent IS NULL
                                 OR (threshold_percent >= 1 AND threshold_percent <= 100))
) ENGINE=InnoDB;

-- One row per (rule, customer) that is CURRENTLY over its threshold. Its presence is the
-- "already alerted" flag: without it every later sale to the same customer would re-send the
-- same warning. The row is deleted when the balance falls back under the threshold, which
-- re-arms the rule — so the shop is told when a customer CROSSES the line, not while they sit
-- above it.
CREATE TABLE debt_alert_states (
  id                 BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  rule_id            BIGINT        NOT NULL,
  customer_id        BIGINT        NOT NULL,
  triggered_at       DATETIME      NOT NULL,
  triggered_balance  NUMERIC(14,2) NOT NULL,
  threshold_at_trigger NUMERIC(14,2) NOT NULL,
  -- FALSE until the morning digest has reported this crossing, so the 07:00 run can list
  -- exactly what happened since it last ran without keeping its own cursor.
  reported_in_digest BOOLEAN       NOT NULL DEFAULT FALSE,
  CONSTRAINT uk_das_rule_customer UNIQUE (rule_id, customer_id),
  CONSTRAINT fk_das_rule     FOREIGN KEY (rule_id)     REFERENCES debt_alert_rules(id) ON DELETE CASCADE,
  CONSTRAINT fk_das_customer FOREIGN KEY (customer_id) REFERENCES customers(id)        ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE INDEX idx_das_pending_digest ON debt_alert_states (reported_in_digest, triggered_at);

-- Seeded disabled: a fresh install must not start messaging a Telegram group nobody configured.
INSERT INTO debt_alert_rules (name, rule_type, threshold_amount, threshold_percent, enabled) VALUES
  ('Chạm hạn mức nợ',        'CREDIT_LIMIT',    NULL,        100, FALSE),
  ('Sắp chạm hạn mức (80%)', 'CREDIT_LIMIT',    NULL,         80, FALSE),
  ('Nợ trên 20 triệu',       'ABSOLUTE_AMOUNT', 20000000.00, NULL, FALSE);
