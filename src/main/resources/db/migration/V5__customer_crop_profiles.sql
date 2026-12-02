-- V5: Customer Crop Profiles
-- WARNING: DROP COLUMN is irreversible — back up data first.

ALTER TABLE customers
    RENAME COLUMN address               TO home_address,
    RENAME COLUMN interest_rate_monthly TO debt_interest_rate,
    RENAME COLUMN grace_period_days     TO debt_interest_grace_days,
    DROP COLUMN land_area,
    DROP COLUMN crop_type,
    DROP COLUMN planting_month,
    DROP COLUMN harvest_month;

CREATE TABLE customer_crops (
    id                     BIGINT        AUTO_INCREMENT PRIMARY KEY,
    customer_id            BIGINT        NOT NULL,
    crop_type              VARCHAR(20)   NOT NULL,
    area_value             NUMERIC(10,4) NOT NULL,
    area_unit              VARCHAR(10)   NOT NULL,
    planting_month         INT           NOT NULL,
    expected_harvest_month INT           NOT NULL,
    notes                  TEXT,
    created_at             TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_crop_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT chk_crop_type    CHECK (crop_type IN ('COFFEE','RICE','DURIAN','PEPPER','FRUIT_TREE','OTHER')),
    CONSTRAINT chk_area_unit    CHECK (area_unit IN ('CONG','SAO','HECTARE')),
    CONSTRAINT chk_planting_month CHECK (planting_month BETWEEN 1 AND 12),
    CONSTRAINT chk_harvest_month  CHECK (expected_harvest_month BETWEEN 1 AND 12)
);

CREATE INDEX idx_crop_customer          ON customer_crops (customer_id);
CREATE INDEX idx_crop_harvest_month     ON customer_crops (expected_harvest_month);
CREATE INDEX idx_crop_customer_harvest  ON customer_crops (customer_id, expected_harvest_month);
