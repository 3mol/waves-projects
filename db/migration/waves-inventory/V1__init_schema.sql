-- waves-inventory V1 初始 schema。
-- Inventory 使用 (warehouse_code, skuCode) 复合业务键 + @Version 乐观锁。

-- ========== warehouse ==========
CREATE TABLE warehouse (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    address     VARCHAR(255) NOT NULL,
    type        VARCHAR(32) NOT NULL,
    status      INTEGER NOT NULL,
    created_at  TIMESTAMP NOT NULL,
    updated_at  TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_warehouse_code ON warehouse (code);

-- ========== inventory ==========
CREATE TABLE inventory (
    id              BIGSERIAL PRIMARY KEY,
    warehouse_code  VARCHAR(255) NOT NULL,
    sku_code        VARCHAR(255) NOT NULL,
    available_qty   INTEGER NOT NULL,
    locked_qty      INTEGER NOT NULL,
    in_transit_qty  INTEGER NOT NULL,
    unavailable_qty INTEGER NOT NULL,
    version         BIGINT,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_inventory_wh_sku ON inventory (warehouse_code, sku_code);
CREATE INDEX idx_inventory_sku ON inventory (sku_code);

-- ========== inventory_transaction ==========
CREATE TABLE inventory_transaction (
    id              BIGSERIAL PRIMARY KEY,
    warehouse_code  VARCHAR(255) NOT NULL,
    sku_code        VARCHAR(255) NOT NULL,
    tx_type         VARCHAR(32) NOT NULL,
    qty_type        VARCHAR(32) NOT NULL,
    quantity        INTEGER NOT NULL,
    balance_before  INTEGER NOT NULL,
    balance_after   INTEGER NOT NULL,
    reference_code  VARCHAR(255) NOT NULL,
    reference_type  VARCHAR(255) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL
);
CREATE INDEX idx_inv_tx_key ON inventory_transaction (warehouse_code, sku_code);
CREATE INDEX idx_inv_tx_ref ON inventory_transaction (reference_code);

-- ========== inbound_order ==========
CREATE TABLE inbound_order (
    id                BIGSERIAL PRIMARY KEY,
    inbound_order_code VARCHAR(255) NOT NULL,
    warehouse_code    VARCHAR(255) NOT NULL,
    source_type       VARCHAR(32) NOT NULL,
    source_code       VARCHAR(255) NOT NULL,
    status            VARCHAR(32) NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_inbound_order_code ON inbound_order (inbound_order_code);

CREATE TABLE inbound_order_item (
    id               BIGSERIAL PRIMARY KEY,
    inbound_order_id BIGINT,
    sku_code         VARCHAR(255) NOT NULL,
    quantity         INTEGER NOT NULL,
    created_at       TIMESTAMP NOT NULL,
    updated_at       TIMESTAMP NOT NULL,
    FOREIGN KEY (inbound_order_id) REFERENCES inbound_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_inbound_order_item_io ON inbound_order_item (inbound_order_id);

-- ========== outbound_order ==========
CREATE TABLE outbound_order (
    id                 BIGSERIAL PRIMARY KEY,
    outbound_order_code VARCHAR(255) NOT NULL,
    warehouse_code     VARCHAR(255) NOT NULL,
    source_type        VARCHAR(32) NOT NULL,
    source_code        VARCHAR(255) NOT NULL,
    status             VARCHAR(32) NOT NULL,
    created_at         TIMESTAMP NOT NULL,
    updated_at         TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_outbound_order_code ON outbound_order (outbound_order_code);

CREATE TABLE outbound_order_item (
    id                BIGSERIAL PRIMARY KEY,
    outbound_order_id BIGINT,
    sku_code          VARCHAR(255) NOT NULL,
    quantity          INTEGER NOT NULL,
    confirmed_quantity INTEGER NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    FOREIGN KEY (outbound_order_id) REFERENCES outbound_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_outbound_order_item_oo ON outbound_order_item (outbound_order_id);
