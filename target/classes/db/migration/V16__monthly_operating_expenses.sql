-- FIN-10: the shop's monthly operating expenses, so the profit dashboard can show a real
-- "lợi nhuận ròng của tháng" instead of a goods margin with a disclaimer.
--
-- Two tables rather than one wide row because "other expenses" is an open list the owner
-- edits from the UI (rent, wages, fuel, repairs…): a fixed set of columns would need a
-- migration every time a new kind of cost appears. Electricity is the one cost the owner
-- always records, so it keeps its own column and is never one of the free-form lines.
--
-- The month key is CHAR(7) 'YYYY-MM', not a DATE and not MySQL's reserved-ish `year_month`
-- name:
--   * a DATE would invite day-of-month bugs (is 2026-11-01 the month or the 1st?),
--   * MySQL has no YEARMONTH type,
--   * CHAR(7) sorts and ranges chronologically as plain text ('2026-02' < '2026-11'), so
--     BETWEEN works without a function call, and
--   * it maps 1:1 onto java.time.YearMonth through an AttributeConverter.
-- A shape CHECK keeps a hand-written INSERT from storing '2026-13' or 'nov-26'.
--
-- Money follows the rest of the schema: NUMERIC(14,2), never a float.
-- No seed rows: a fresh install has no expenses, and a zero row would be indistinguishable
-- from "the owner has told us the electricity bill was 0".

CREATE TABLE monthly_operating_expenses (
  id               BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  period_month     CHAR(7)       NOT NULL,
  electricity_cost NUMERIC(14,2) NOT NULL DEFAULT 0.00,
  note             VARCHAR(500)      NULL,
  created_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  -- One record per calendar month: the month IS the identity of the resource, which is why
  -- the API upserts on PUT /api/v1/expenses/monthly/{periodMonth} instead of POSTing.
  CONSTRAINT uk_moe_period_month UNIQUE (period_month),
  CONSTRAINT chk_moe_period_month_shape CHECK (period_month REGEXP '^[0-9]{4}-(0[1-9]|1[0-2])$'),
  CONSTRAINT chk_moe_electricity CHECK (electricity_cost >= 0)
) ENGINE=InnoDB;

-- Zero or more free-form expense lines for one month. Deleting the month deletes its lines
-- (ON DELETE CASCADE here, orphanRemoval on the JPA side) — a line without its month has no
-- meaning and would silently inflate nothing.
CREATE TABLE monthly_expense_lines (
  id         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  expense_id BIGINT        NOT NULL,
  label      VARCHAR(100)  NOT NULL,
  amount     NUMERIC(14,2) NOT NULL,
  -- Server-assigned from the request list's index, so the UI's row order survives a reload.
  sort_order INT           NOT NULL DEFAULT 0,
  CONSTRAINT fk_mel_expense FOREIGN KEY (expense_id)
      REFERENCES monthly_operating_expenses(id) ON DELETE CASCADE,
  CONSTRAINT chk_mel_amount CHECK (amount >= 0)
) ENGINE=InnoDB;

CREATE INDEX idx_mel_expense ON monthly_expense_lines (expense_id);
