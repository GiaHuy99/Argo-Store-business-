CREATE TABLE sale_returns (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    original_sale_id    BIGINT NOT NULL,
    line_item_id        BIGINT NOT NULL,
    return_qty          NUMERIC(10,4) NOT NULL,
    base_qty_restored   NUMERIC(12,4) NOT NULL,
    returned_at         TIMESTAMP NOT NULL,
    reason              TEXT,
    CONSTRAINT fk_sret_sale      FOREIGN KEY (original_sale_id) REFERENCES sale_transactions(id),
    CONSTRAINT fk_sret_line_item FOREIGN KEY (line_item_id)     REFERENCES sale_line_items(id)
);
