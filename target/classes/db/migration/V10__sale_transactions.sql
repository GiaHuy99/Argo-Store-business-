CREATE TABLE sale_transactions (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_ref VARCHAR(50) NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    total_amount    NUMERIC(12,2) NOT NULL,
    total_cost      NUMERIC(12,2) NOT NULL,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sale_transaction_ref UNIQUE (transaction_ref)
);

CREATE TABLE sale_line_items (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    sale_id             BIGINT NOT NULL,
    product_id          BIGINT NOT NULL,
    packaging_unit_id   BIGINT NOT NULL,
    qty                 NUMERIC(10,4) NOT NULL,
    base_qty_deducted   NUMERIC(12,4) NOT NULL,
    unit_price          NUMERIC(12,2) NOT NULL,
    cost_price_base     NUMERIC(12,4) NOT NULL,
    subtotal            NUMERIC(12,2) NOT NULL,
    CONSTRAINT fk_sli_sale          FOREIGN KEY (sale_id)           REFERENCES sale_transactions(id),
    CONSTRAINT fk_sli_product       FOREIGN KEY (product_id)        REFERENCES products(id),
    CONSTRAINT fk_sli_packaging_unit FOREIGN KEY (packaging_unit_id) REFERENCES product_packaging_units(id)
);
