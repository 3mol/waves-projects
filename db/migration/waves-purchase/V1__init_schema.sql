-- waves-purchase V1 初始 schema。

-- ========== supplier ==========
CREATE TABLE supplier (
    id            BIGSERIAL PRIMARY KEY,
    code          VARCHAR(255) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    contact_name  VARCHAR(255),
    contact_phone VARCHAR(255),
    address       VARCHAR(255) NOT NULL,
    status        INTEGER NOT NULL,
    created_at    TIMESTAMP NOT NULL,
    updated_at    TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_supplier_code ON supplier (code);

-- ========== purchase_order ==========
CREATE TABLE purchase_order (
    id                  BIGSERIAL PRIMARY KEY,
    purchase_order_code VARCHAR(255) NOT NULL,
    supplier_code       VARCHAR(255) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    total_amount        NUMERIC(19, 4) NOT NULL,
    created_at          TIMESTAMP NOT NULL,
    updated_at          TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_purchase_order_code ON purchase_order (purchase_order_code);
CREATE INDEX idx_purchase_order_supplier ON purchase_order (supplier_code);

CREATE TABLE purchase_order_item (
    id                BIGSERIAL PRIMARY KEY,
    purchase_order_id BIGINT,
    sku_code          VARCHAR(255) NOT NULL,
    quantity          INTEGER NOT NULL,
    unit_price        NUMERIC(19, 4) NOT NULL,
    received_quantity INTEGER NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    FOREIGN KEY (purchase_order_id) REFERENCES purchase_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_purchase_order_item_po ON purchase_order_item (purchase_order_id);

-- ========== receive_order ==========
CREATE TABLE receive_order (
    id                BIGSERIAL PRIMARY KEY,
    receive_order_code VARCHAR(255) NOT NULL,
    supplier_code     VARCHAR(255) NOT NULL,
    warehouse_code    VARCHAR(255) NOT NULL,
    status            VARCHAR(32) NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_receive_order_code ON receive_order (receive_order_code);

CREATE TABLE receive_order_item (
    id                BIGSERIAL PRIMARY KEY,
    receive_order_id  BIGINT,
    purchase_order_code VARCHAR(255) NOT NULL,
    sku_code          VARCHAR(255) NOT NULL,
    quantity          INTEGER NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    FOREIGN KEY (receive_order_id) REFERENCES receive_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_receive_order_item_ro ON receive_order_item (receive_order_id);

-- ========== purchase_return ==========
CREATE TABLE purchase_return (
    id                BIGSERIAL PRIMARY KEY,
    return_code       VARCHAR(255) NOT NULL,
    supplier_code     VARCHAR(255) NOT NULL,
    purchase_order_code VARCHAR(255),
    status            VARCHAR(32) NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_purchase_return_code ON purchase_return (return_code);

CREATE TABLE purchase_return_item (
    id                 BIGSERIAL PRIMARY KEY,
    purchase_return_id BIGINT,
    sku_code           VARCHAR(255) NOT NULL,
    quantity           INTEGER NOT NULL,
    unit_price         NUMERIC(19, 4) NOT NULL,
    created_at         TIMESTAMP NOT NULL,
    updated_at         TIMESTAMP NOT NULL,
    FOREIGN KEY (purchase_return_id) REFERENCES purchase_return (id) ON DELETE CASCADE
);
CREATE INDEX idx_purchase_return_item_pr ON purchase_return_item (purchase_return_id);
