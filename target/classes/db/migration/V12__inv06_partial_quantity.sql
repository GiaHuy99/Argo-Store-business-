-- INV-06: partial-quantity products, package tracking, dual pricing, shrinkage as loss, idempotency.
-- See .team/contracts.md "Contracts: INV-06" section B.

-- 1. Products
ALTER TABLE products
  MODIFY stock_base_qty NUMERIC(16,4) NOT NULL DEFAULT 0,
  ADD COLUMN sale_mode VARCHAR(20) NOT NULL DEFAULT 'WHOLE_UNIT',
  ADD CONSTRAINT chk_products_sale_mode CHECK (sale_mode IN ('WHOLE_UNIT','PARTIAL')),
  ADD CONSTRAINT chk_products_stock_nonneg CHECK (stock_base_qty >= 0);

-- 2. Packaging units: dual pricing, package tracking, partial rules
ALTER TABLE product_packaging_units
  DROP CHECK chk_ppu_wholesale,
  DROP CHECK chk_ppu_retail;
ALTER TABLE product_packaging_units
  RENAME COLUMN wholesale_price TO whole_package_price,
  RENAME COLUMN retail_price    TO partial_price;
ALTER TABLE product_packaging_units
  MODIFY whole_package_price NUMERIC(12,2) NULL,
  MODIFY partial_price       NUMERIC(12,2) NULL,
  ADD COLUMN is_package   BOOLEAN NOT NULL DEFAULT TRUE,
  ADD COLUMN sealed_count INT NOT NULL DEFAULT 0,
  ADD COLUMN min_sale_qty NUMERIC(10,3) NULL,
  ADD COLUMN qty_step     NUMERIC(10,3) NULL,
  ADD CONSTRAINT chk_ppu_whole_price   CHECK (whole_package_price IS NULL OR whole_package_price >= 0),
  ADD CONSTRAINT chk_ppu_partial_price CHECK (partial_price IS NULL OR partial_price >= 0),
  ADD CONSTRAINT chk_ppu_sealed        CHECK (sealed_count >= 0),
  ADD CONSTRAINT chk_ppu_min_sale      CHECK (min_sale_qty IS NULL OR min_sale_qty > 0),
  ADD CONSTRAINT chk_ppu_step          CHECK (qty_step IS NULL OR qty_step > 0);

-- 3. Initial sealed counts (D6): largest active package unit per product.
--    Temporary table avoids MySQL error 1093 (target table referenced in subquery).
CREATE TEMPORARY TABLE tmp_largest_unit AS
SELECT p.id AS product_id, p.stock_base_qty,
       (SELECT u2.id FROM product_packaging_units u2
         WHERE u2.product_id = p.id AND u2.is_active = TRUE AND u2.is_package = TRUE
         ORDER BY u2.conversion_factor DESC, u2.id ASC LIMIT 1) AS unit_id
FROM products p;
UPDATE product_packaging_units u
JOIN tmp_largest_unit x ON x.unit_id = u.id
SET u.sealed_count = FLOOR(x.stock_base_qty / u.conversion_factor);
DROP TEMPORARY TABLE tmp_largest_unit;

-- 4. Stock receipts: shrinkage recorded separately (INV-04 amended)
ALTER TABLE stock_receipts
  RENAME COLUMN net_base_qty TO received_base_qty;
ALTER TABLE stock_receipts
  MODIFY received_base_qty NUMERIC(16,4) NOT NULL,
  ADD COLUMN shrinkage_rate     NUMERIC(5,4)  NOT NULL DEFAULT 0.0200,
  ADD COLUMN shrinkage_base_qty NUMERIC(16,4) NOT NULL DEFAULT 0,
  ADD COLUMN shrinkage_cost     NUMERIC(14,2) NOT NULL DEFAULT 0;
-- Backfill old receipts (old rule: received_base_qty held 98% of the delivery). Not recalculated (BR-25).
UPDATE stock_receipts r
JOIN product_packaging_units u ON u.id = r.packaging_unit_id
SET r.shrinkage_base_qty = r.received_qty * u.conversion_factor - r.received_base_qty,
    r.shrinkage_cost     = ROUND((r.received_qty * u.conversion_factor - r.received_base_qty)
                                 * (r.purchase_price_per_unit / u.conversion_factor), 2);

-- 5. Sale lines: snapshot of mode / price type, entry grouping, wider base qty
ALTER TABLE sale_line_items
  MODIFY base_qty_deducted NUMERIC(16,4) NOT NULL,
  ADD COLUMN sale_mode   VARCHAR(20) NOT NULL DEFAULT 'WHOLE_UNIT',
  ADD COLUMN price_type  VARCHAR(10) NOT NULL DEFAULT 'WHOLE',
  ADD COLUMN entry_index INT NOT NULL DEFAULT 0,
  ADD CONSTRAINT chk_sli_price_type CHECK (price_type IN ('WHOLE','PARTIAL'));

CREATE TABLE sale_line_pack_events (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  line_item_id      BIGINT NOT NULL,
  packaging_unit_id BIGINT NOT NULL,
  event_type        VARCHAR(10) NOT NULL,
  pack_count        INT NOT NULL,
  CONSTRAINT fk_slpe_line FOREIGN KEY (line_item_id)      REFERENCES sale_line_items(id),
  CONSTRAINT fk_slpe_unit FOREIGN KEY (packaging_unit_id) REFERENCES product_packaging_units(id),
  CONSTRAINT chk_slpe_type  CHECK (event_type IN ('TAKEN','OPENED')),
  CONSTRAINT chk_slpe_count CHECK (pack_count > 0)
);
CREATE INDEX idx_slpe_line ON sale_line_pack_events(line_item_id);

-- 6. Returns
ALTER TABLE sale_returns
  MODIFY base_qty_restored NUMERIC(16,4) NOT NULL,
  ADD COLUMN restored_sealed_count INT NOT NULL DEFAULT 0,
  ADD COLUMN refund_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD CONSTRAINT chk_sret_sealed CHECK (restored_sealed_count >= 0);
UPDATE sale_returns r
JOIN sale_line_items li ON li.id = r.line_item_id
SET r.refund_amount = ROUND(r.return_qty * li.unit_price, 2);

-- 7. Idempotency (D8)
CREATE TABLE idempotency_records (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  idempotency_key VARCHAR(64)  NOT NULL,
  endpoint        VARCHAR(40)  NOT NULL,
  request_hash    CHAR(64)     NOT NULL,
  resource_id     BIGINT       NOT NULL,
  created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_idem_key_endpoint UNIQUE (idempotency_key, endpoint)
);
