-- 调拨域 DDD 改造第 2 步（#43）：调拨单聚合收口——数量列退役为流水、额度流水、取消留痕、标签、履约挂接。
-- 按全新项目处理，无存量数据迁移（数量直接以流水为单一事实来源）。

-- ========== transfer_order：新列 ==========
ALTER TABLE transfer_order ADD COLUMN fulfillment_code VARCHAR(64);
ALTER TABLE transfer_order ADD COLUMN version        BIGINT NOT NULL DEFAULT 0;
CREATE INDEX idx_transfer_order_fulfillment ON transfer_order (fulfillment_code);

-- ========== transfer_item：数量列退役（行表仅保留 SKU 标识列） ==========
ALTER TABLE transfer_item DROP COLUMN IF EXISTS quantity;
ALTER TABLE transfer_item DROP COLUMN IF EXISTS dispatched_quantity;
ALTER TABLE transfer_item DROP COLUMN IF EXISTS delivered_quantity;

-- ========== transfer_item_quantity_flow（行级数量流水，值语义集合表） ==========
CREATE TABLE transfer_item_quantity_flow (
    transfer_item_id BIGINT      NOT NULL,
    kind            VARCHAR(32) NOT NULL,
    qty             INTEGER     NOT NULL,
    source_ref      VARCHAR(64) NOT NULL,
    operator_id     VARCHAR(64) NOT NULL,
    operator_name   VARCHAR(64) NOT NULL,
    created_at      TIMESTAMP   NOT NULL,
    CONSTRAINT fk_item_flow_transfer_item
        FOREIGN KEY (transfer_item_id) REFERENCES transfer_item (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_item_flow_dedupe ON transfer_item_quantity_flow (transfer_item_id, kind, source_ref);

-- ========== transfer_order_quota_flow（根级额度流水） ==========
CREATE TABLE transfer_order_quota_flow (
    transfer_order_id BIGINT      NOT NULL,
    sku_code          VARCHAR(64) NOT NULL,
    kind              VARCHAR(32) NOT NULL,
    qty               INTEGER     NOT NULL,
    source_ref        VARCHAR(64) NOT NULL,
    operator_id       VARCHAR(64) NOT NULL,
    operator_name     VARCHAR(64) NOT NULL,
    created_at        TIMESTAMP   NOT NULL,
    CONSTRAINT fk_quota_flow_transfer_order
        FOREIGN KEY (transfer_order_id) REFERENCES transfer_order (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_quota_flow_dedupe ON transfer_order_quota_flow (transfer_order_id, sku_code, kind, source_ref);

-- ========== transfer_cancel_detail（取消留痕） ==========
CREATE TABLE transfer_cancel_detail (
    id                BIGSERIAL   PRIMARY KEY,
    transfer_order_id BIGINT      NOT NULL,
    type              VARCHAR(16) NOT NULL,
    reason            VARCHAR(512) NOT NULL,
    operator_id       VARCHAR(64) NOT NULL,
    operator_name     VARCHAR(64) NOT NULL,
    created_at        TIMESTAMP   NOT NULL
);
CREATE INDEX idx_cancel_detail_order ON transfer_cancel_detail (transfer_order_id);

CREATE TABLE transfer_cancel_detail_item (
    cancel_detail_id BIGINT      NOT NULL,
    sku_code         VARCHAR(64) NOT NULL,
    quantity         INTEGER     NOT NULL,
    CONSTRAINT fk_cancel_item_detail
        FOREIGN KEY (cancel_detail_id) REFERENCES transfer_cancel_detail (id) ON DELETE CASCADE
);

-- ========== transfer_order_label（流程标签轴） ==========
CREATE TABLE transfer_order_label (
    transfer_order_id BIGINT      NOT NULL,
    label             VARCHAR(64) NOT NULL,
    CONSTRAINT fk_label_transfer_order
        FOREIGN KEY (transfer_order_id) REFERENCES transfer_order (id) ON DELETE CASCADE
);
