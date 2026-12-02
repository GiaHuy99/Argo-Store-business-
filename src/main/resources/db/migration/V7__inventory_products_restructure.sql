-- Drop legacy table superseded by stock_receipts (no other FK dependents)
DROP TABLE IF EXISTS inventory_receipts;

-- M4: Increase avg_cost_price_base precision to NUMERIC(16,4) for WAC accuracy
-- This must run before the DROP COLUMN statements below
ALTER TABLE products MODIFY avg_cost_price_base NUMERIC(16,4) NOT NULL DEFAULT 0;

-- Remove legacy pricing/unit columns and add new columns
ALTER TABLE products
  DROP COLUMN pack_unit,
  DROP COLUMN pack_to_base_ratio,
  DROP COLUMN selling_price_pack,
  DROP COLUMN selling_price_base,
  ADD COLUMN description TEXT NULL,
  ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX idx_products_name ON products(name);
