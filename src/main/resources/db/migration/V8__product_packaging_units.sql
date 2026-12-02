CREATE TABLE product_packaging_units (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id       BIGINT NOT NULL,
    unit_name        VARCHAR(100) NOT NULL,
    conversion_factor NUMERIC(14,4) NOT NULL,
    wholesale_price  NUMERIC(12,2) NOT NULL DEFAULT 0,
    retail_price     NUMERIC(12,2) NOT NULL DEFAULT 0,
    is_default       BOOLEAN NOT NULL DEFAULT FALSE,
    is_active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ppu_product        FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT chk_ppu_conversion    CHECK (conversion_factor > 0),
    CONSTRAINT chk_ppu_wholesale     CHECK (wholesale_price >= 0),
    CONSTRAINT chk_ppu_retail        CHECK (retail_price >= 0)
);
