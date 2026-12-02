CREATE TABLE stock_receipts (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id              BIGINT NOT NULL,
    packaging_unit_id       BIGINT NOT NULL,
    received_qty            NUMERIC(12,4) NOT NULL,
    net_base_qty            NUMERIC(12,4) NOT NULL,
    purchase_price_per_unit NUMERIC(12,4) NOT NULL,
    previous_avg_cost       NUMERIC(12,4) NOT NULL,
    new_avg_cost            NUMERIC(12,4) NOT NULL,
    received_at             TIMESTAMP NOT NULL,
    notes                   TEXT,
    CONSTRAINT fk_sr_product       FOREIGN KEY (product_id)        REFERENCES products(id),
    CONSTRAINT fk_sr_packaging_unit FOREIGN KEY (packaging_unit_id) REFERENCES product_packaging_units(id)
);
