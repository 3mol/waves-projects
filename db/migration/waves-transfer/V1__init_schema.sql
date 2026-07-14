-- waves-transfer 初始 schema：调拨单、调拨明细、箱、箱明细。
-- 字段定义与 waves-transfer/.../entity/TransferOrder.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

-- ========== transfer_order ==========
CREATE TABLE transfer_order (
    id                  BIGSERIAL   PRIMARY KEY,
    transfer_order_code VARCHAR(64) NOT NULL,
    from_warehouse_code VARCHAR(32) NOT NULL,
    to_warehouse_code   VARCHAR(32) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    outbound_order_code VARCHAR(64),
    remark              TEXT,
    confirmed_at        TIMESTAMP,
    completed_at        TIMESTAMP,
    cancelled_at        TIMESTAMP,
    created_at          TIMESTAMP   NOT NULL,
    updated_at          TIMESTAMP   NOT NULL
);
CREATE UNIQUE INDEX idx_transfer_order_code ON transfer_order (transfer_order_code);
CREATE INDEX idx_transfer_order_outbound     ON transfer_order (outbound_order_code);

-- ========== transfer_item ==========
CREATE TABLE transfer_item (
    id                  BIGSERIAL   PRIMARY KEY,
    transfer_order_id   BIGINT      NOT NULL,
    transfer_order_code VARCHAR(64) NOT NULL,
    sku_code            VARCHAR(64) NOT NULL,
    quantity            INTEGER     NOT NULL,
    dispatched_quantity INTEGER     NOT NULL,
    delivered_quantity  INTEGER     NOT NULL,
    created_at          TIMESTAMP   NOT NULL,
    updated_at          TIMESTAMP   NOT NULL,
    CONSTRAINT fk_transfer_item_transfer_order
        FOREIGN KEY (transfer_order_id) REFERENCES transfer_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_transfer_item_sku      ON transfer_item (sku_code);
CREATE INDEX idx_transfer_item_order    ON transfer_item (transfer_order_id);

-- ========== box ==========
CREATE TABLE box (
    id                  BIGSERIAL   PRIMARY KEY,
    transfer_order_id   BIGINT      NOT NULL,
    box_code            VARCHAR(64) NOT NULL,
    transfer_order_code VARCHAR(64) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    shipment_code       VARCHAR(64),
    dispatched_at       TIMESTAMP,
    delivered_at        TIMESTAMP,
    created_at          TIMESTAMP   NOT NULL,
    updated_at          TIMESTAMP   NOT NULL,
    CONSTRAINT fk_box_transfer_order
        FOREIGN KEY (transfer_order_id) REFERENCES transfer_order (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_box_code        ON box (box_code);
CREATE INDEX        idx_box_transfer    ON box (transfer_order_code);
CREATE INDEX        idx_box_shipment    ON box (shipment_code);

-- ========== box_item ==========
CREATE TABLE box_item (
    id      BIGSERIAL   PRIMARY KEY,
    box_id  BIGINT      NOT NULL,
    sku_code VARCHAR(64) NOT NULL,
    quantity INTEGER     NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_box_item_box
        FOREIGN KEY (box_id) REFERENCES box (id) ON DELETE CASCADE
);
CREATE INDEX idx_box_item_box   ON box_item (box_id);
CREATE INDEX idx_box_item_sku   ON box_item (sku_code);
