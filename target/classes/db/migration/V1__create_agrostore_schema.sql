CREATE TABLE products (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    category VARCHAR(50) NOT NULL,
    product_type VARCHAR(20) NOT NULL,
    pack_unit VARCHAR(20) NOT NULL,
    base_unit VARCHAR(20) NOT NULL,
    pack_to_base_ratio NUMERIC(10, 2) NOT NULL DEFAULT 1.0,
    stock_base_qty NUMERIC(12, 2) NOT NULL DEFAULT 0,
    avg_cost_price_base NUMERIC(12, 2) NOT NULL DEFAULT 0,
    selling_price_pack NUMERIC(12, 2) NOT NULL,
    selling_price_base NUMERIC(12, 2) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE inventory_receipts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT REFERENCES products(id),
    pack_qty_imported NUMERIC(10, 2) NOT NULL,
    total_base_qty NUMERIC(12, 2) NOT NULL,
    import_price_per_pack NUMERIC(12, 2) NOT NULL,
    import_timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE customers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(100) NOT NULL,
    phone VARCHAR(20) UNIQUE,
    address TEXT,
    delivery_address TEXT,
    land_area NUMERIC(10, 2),
    crop_type VARCHAR(100),
    planting_month INT,
    harvest_month INT,
    credit_limit NUMERIC(12, 2) DEFAULT 0,
    current_debt_principal NUMERIC(12, 2) DEFAULT 0,
    current_debt_interest NUMERIC(12, 2) DEFAULT 0,
    interest_rate_monthly NUMERIC(5, 2) DEFAULT 0,
    grace_period_days INT DEFAULT 30,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id BIGINT REFERENCES customers(id),
    total_amount NUMERIC(12, 2) NOT NULL,
    total_cost NUMERIC(12, 2) NOT NULL,
    payment_type VARCHAR(20) NOT NULL,
    due_date DATE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE order_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT REFERENCES orders(id),
    product_id BIGINT REFERENCES products(id),
    unit_sold VARCHAR(20) NOT NULL,
    quantity_sold NUMERIC(10, 2) NOT NULL,
    converted_base_qty NUMERIC(10, 2) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    cost_price_base NUMERIC(12, 2) NOT NULL,
    subtotal NUMERIC(12, 2) NOT NULL
);

CREATE TABLE debt_payments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id BIGINT REFERENCES customers(id),
    amount_paid NUMERIC(12, 2) NOT NULL,
    interest_paid NUMERIC(12, 2) NOT NULL,
    principal_paid NUMERIC(12, 2) NOT NULL,
    payment_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
