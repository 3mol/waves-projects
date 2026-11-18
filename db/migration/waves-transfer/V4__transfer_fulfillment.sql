-- 调拨域 DDD 改造第 3 步（#44）：TransferFulfillment 履约聚合（Box 迁入）。
-- 按全新项目处理，无存量数据迁移：box 表归属从调拨单切到履约（不携带单据归属，提示列替代）。

-- ========== transfer_fulfillment ==========
CREATE TABLE transfer_fulfillment (
    id                  BIGSERIAL   PRIMARY KEY,
    fulfillment_code    VARCHAR(64) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    to_warehouse_code   VARCHAR(32) NOT NULL,
    channel_code        VARCHAR(64),
    remark              TEXT,
    version             BIGINT      NOT NULL,
    created_at          TIMESTAMP   NOT NULL,
    updated_at          TIMESTAMP   NOT NULL
);
CREATE UNIQUE INDEX idx_transfer_fulfillment_code ON transfer_fulfillment (fulfillment_code);

-- ========== fulfillment_member_order（成员清单：交运前可追加） ==========
CREATE TABLE fulfillment_member_order (
    transfer_fulfillment_id BIGINT      NOT NULL,
    transfer_order_code     VARCHAR(64) NOT NULL,
    CONSTRAINT fk_ff_member_fulfillment
        FOREIGN KEY (transfer_fulfillment_id) REFERENCES transfer_fulfillment (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_ff_member_unique ON fulfillment_member_order (transfer_fulfillment_id, transfer_order_code);

-- ========== box：归属切到履约，去除单据归属列 ==========
ALTER TABLE box DROP COLUMN IF EXISTS transfer_order_id;
ALTER TABLE box DROP COLUMN IF EXISTS transfer_order_code;
ALTER TABLE box ADD COLUMN transfer_fulfillment_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE box ADD COLUMN pack_for_order_code    VARCHAR(64);
ALTER TABLE box ADD COLUMN inbound_order_code    VARCHAR(64);
ALTER TABLE box ADD COLUMN weight                NUMERIC(18,4);
ALTER TABLE box ADD COLUMN length                NUMERIC(18,4);
ALTER TABLE box ADD COLUMN width                 NUMERIC(18,4);
ALTER TABLE box ADD COLUMN height                NUMERIC(18,4);
ALTER TABLE box ALTER COLUMN transfer_fulfillment_id DROP DEFAULT;
ALTER TABLE box ADD CONSTRAINT fk_box_transfer_fulfillment
    FOREIGN KEY (transfer_fulfillment_id) REFERENCES transfer_fulfillment (id) ON DELETE CASCADE;
CREATE INDEX idx_box_fulfillment ON box (transfer_fulfillment_id);
CREATE INDEX idx_box_inbound     ON box (inbound_order_code);

-- ========== inbound_order_link（目的仓在途链接，一单多箱共用） ==========
CREATE TABLE inbound_order_link (
    id                BIGSERIAL   PRIMARY KEY,
    transfer_fulfillment_id BIGINT      NOT NULL,
    shipment_code     VARCHAR(64) NOT NULL,
    inbound_order_code VARCHAR(64) NOT NULL,
    confirmed         BOOLEAN     NOT NULL,
    created_at        TIMESTAMP   NOT NULL,
    updated_at        TIMESTAMP   NOT NULL,
    CONSTRAINT fk_inbound_link_fulfillment
        FOREIGN KEY (transfer_fulfillment_id) REFERENCES transfer_fulfillment (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_inbound_link_code ON inbound_order_link (inbound_order_code);

-- ========== fulfillment_dispatch_allocation（交运归集分配留档） ==========
CREATE TABLE fulfillment_dispatch_allocation (
    transfer_fulfillment_id BIGINT      NOT NULL,
    shipment_code           VARCHAR(64) NOT NULL,
    transfer_order_code     VARCHAR(64) NOT NULL,
    sku_code                VARCHAR(64) NOT NULL,
    quantity                INTEGER     NOT NULL,
    CONSTRAINT fk_alloc_fulfillment
        FOREIGN KEY (transfer_fulfillment_id) REFERENCES transfer_fulfillment (id) ON DELETE CASCADE
);
CREATE INDEX idx_alloc_fulfillment ON fulfillment_dispatch_allocation (transfer_fulfillment_id);
CREATE INDEX idx_alloc_order       ON fulfillment_dispatch_allocation (transfer_order_code);
