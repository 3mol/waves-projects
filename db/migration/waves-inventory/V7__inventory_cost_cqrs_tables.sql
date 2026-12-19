-- 阶段 3 第 3 站：存货移动加权平均（WAC）CQRS 核心表、调拨在途成本、月结期间与不可篡改审计链

-- 1. 出入库明细追加可空成本快照列（兼容手工/无成本旧单据）
ALTER TABLE inbound_order_item
    ADD COLUMN unit_cost_base  NUMERIC(19, 6) NULL,
    ADD COLUMN total_cost_base NUMERIC(19, 4) NULL,
    ADD COLUMN currency_code   VARCHAR(16)    NULL,
    ADD COLUMN exchange_rate   NUMERIC(19, 6) NULL;

ALTER TABLE outbound_order_item
    ADD COLUMN unit_cost_base  NUMERIC(19, 6) NULL,
    ADD COLUMN total_cost_base NUMERIC(19, 4) NULL,
    ADD COLUMN currency_code   VARCHAR(16)    NULL,
    ADD COLUMN exchange_rate   NUMERIC(19, 6) NULL;

-- 2. Write Side：不可变成本凭证流（Append-Only 唯一事实源）
CREATE TABLE inventory_cost_ledger (
    id                    BIGSERIAL      PRIMARY KEY,
    ledger_code           VARCHAR(64)    NOT NULL,
    warehouse_code        VARCHAR(64)    NOT NULL,
    sku_code              VARCHAR(64)    NOT NULL,
    ledger_seq            BIGINT         NOT NULL,
    period_key            VARCHAR(7)     NOT NULL,
    idempotency_key       VARCHAR(128)   NOT NULL,
    entry_type            VARCHAR(32)    NOT NULL,
    source_doc_type       VARCHAR(32)    NOT NULL,
    source_doc_code       VARCHAR(128)   NOT NULL,
    reversal_of_ledger_id BIGINT         NULL,
    effective_target_seq  BIGINT         NULL,
    batch_adjust_code     VARCHAR(64)    NULL,
    qty_delta             INT            NOT NULL,
    cost_delta_base       NUMERIC(19, 4) NOT NULL,
    unit_cost_applied     NUMERIC(19, 6) NOT NULL,
    currency_code         VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    exchange_rate         NUMERIC(19, 6) NOT NULL DEFAULT 1.000000,
    original_amount       NUMERIC(19, 4) NULL,
    occurred_at           TIMESTAMP      NOT NULL,
    created_by            VARCHAR(64)    NOT NULL DEFAULT 'SYSTEM',
    created_at            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_ledger_code UNIQUE (ledger_code),
    CONSTRAINT uk_cost_ledger_idempotency UNIQUE (idempotency_key),
    CONSTRAINT uk_cost_ledger_wh_sku_seq UNIQUE (warehouse_code, sku_code, ledger_seq)
);

CREATE INDEX idx_cost_ledger_doc ON inventory_cost_ledger (source_doc_type, source_doc_code);
CREATE INDEX idx_cost_ledger_wh_sku_period ON inventory_cost_ledger (warehouse_code, sku_code, period_key);
CREATE UNIQUE INDEX uk_cost_ledger_reversal_once ON inventory_cost_ledger (reversal_of_ledger_id)
    WHERE reversal_of_ledger_id IS NOT NULL;

-- 3. Read Side：当前实时存货成本快照
CREATE TABLE inventory_cost_snapshot (
    id                   BIGSERIAL      PRIMARY KEY,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    on_hand_qty          INT            NOT NULL DEFAULT 0,
    total_cost_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    moving_avg_unit_cost NUMERIC(19, 6) NOT NULL DEFAULT 0,
    last_ledger_seq      BIGINT         NOT NULL DEFAULT 0,
    snapshot_version     BIGINT         NOT NULL DEFAULT 0,
    projection_epoch     BIGINT         NOT NULL DEFAULT 1,
    last_cost_change_at  TIMESTAMP      NULL,
    version              BIGINT         NOT NULL DEFAULT 0,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_snapshot_wh_sku UNIQUE (warehouse_code, sku_code)
);

-- 4. Read Side：多 Epoch / 多版本价格快照时间线（绝不覆写旧行）
CREATE TABLE inventory_cost_price_snapshot (
    id                  BIGSERIAL      PRIMARY KEY,
    warehouse_code      VARCHAR(64)    NOT NULL,
    sku_code            VARCHAR(64)    NOT NULL,
    projection_epoch    BIGINT         NOT NULL DEFAULT 1,
    snapshot_version    BIGINT         NOT NULL,
    ledger_seq          BIGINT         NOT NULL,
    ledger_id           BIGINT         NOT NULL,
    effective_at        TIMESTAMP      NOT NULL,
    change_type         VARCHAR(32)    NOT NULL,
    qty_before          INT            NOT NULL,
    qty_after           INT            NOT NULL,
    total_cost_before   NUMERIC(19, 4) NOT NULL,
    total_cost_after    NUMERIC(19, 4) NOT NULL,
    unit_cost_before    NUMERIC(19, 6) NOT NULL,
    unit_cost_after     NUMERIC(19, 6) NOT NULL,
    is_active           BOOLEAN        NOT NULL DEFAULT TRUE,
    superseded_by_epoch BIGINT         NULL,
    adjustment_code     VARCHAR(64)    NULL,
    audit_code          VARCHAR(64)    NOT NULL,
    created_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_price_snap_wh_sku_epoch_ver UNIQUE (warehouse_code, sku_code, projection_epoch, snapshot_version)
);

CREATE INDEX idx_price_snap_active ON inventory_cost_price_snapshot (warehouse_code, sku_code, is_active, effective_at DESC);

-- 5. 红冲 / 蓝减 / 蓝补 / 人工重估指令主表（第 4 步读写）
CREATE TABLE inventory_cost_adjustment (
    id                   BIGSERIAL      PRIMARY KEY,
    adjustment_code      VARCHAR(64)    NOT NULL,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    adjustment_type      VARCHAR(32)    NOT NULL,
    adjustment_mode      VARCHAR(32)    NOT NULL,
    allocation_strategy  VARCHAR(32)    NULL,
    source_doc_type      VARCHAR(32)    NOT NULL,
    source_doc_code      VARCHAR(128)   NOT NULL,
    target_ledger_id     BIGINT         NULL,
    batch_adjust_code    VARCHAR(64)    NULL,
    original_batch_qty   INT            NULL,
    delta_qty            INT            NOT NULL DEFAULT 0,
    delta_cost_base      NUMERIC(19, 4) NOT NULL,
    absorbed_cost_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    variance_cost_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    period_key           VARCHAR(7)     NOT NULL,
    reason_code          VARCHAR(64)    NOT NULL,
    reason_detail        VARCHAR(500)   NOT NULL,
    operator_id          VARCHAR(64)    NOT NULL,
    audit_code           VARCHAR(64)    NOT NULL,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_adjustment_code UNIQUE (adjustment_code)
);

CREATE INDEX idx_cost_adj_wh_sku ON inventory_cost_adjustment (warehouse_code, sku_code, created_at DESC);

-- 6. 成本差异台账（零库存 / 部分已售 / 防负触底 / 退货价差 / 追溯 COGS 调整）
CREATE TABLE cost_variance_entry (
    id                   BIGSERIAL      PRIMARY KEY,
    variance_code        VARCHAR(64)    NOT NULL,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    period_key           VARCHAR(7)     NOT NULL,
    variance_type        VARCHAR(32)    NOT NULL,
    amount_base          NUMERIC(19, 4) NOT NULL,
    source_doc_type      VARCHAR(32)    NOT NULL,
    source_doc_code      VARCHAR(128)   NOT NULL,
    ledger_id            BIGINT         NULL,
    adjustment_code      VARCHAR(64)    NULL,
    remark               VARCHAR(500)   NULL,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_variance_code UNIQUE (variance_code)
);

CREATE INDEX idx_cost_var_wh_sku ON cost_variance_entry (warehouse_code, sku_code, period_key);

-- 7. 调拨在途成本表（源仓交运挂账 → 目的仓签收 + 头程运费资本化核销）
CREATE TABLE transfer_in_transit_cost (
    id                       BIGSERIAL      PRIMARY KEY,
    shipment_code            VARCHAR(128)   NOT NULL,
    transfer_order_code      VARCHAR(128)   NOT NULL,
    from_warehouse_code      VARCHAR(64)    NOT NULL,
    to_warehouse_code        VARCHAR(64)    NOT NULL,
    sku_code                 VARCHAR(64)    NOT NULL,
    quantity                 INT            NOT NULL,
    goods_cost_base          NUMERIC(19, 4) NOT NULL,
    allocated_freight_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    status                   VARCHAR(16)    NOT NULL,
    outbound_order_code      VARCHAR(128)   NULL,
    inbound_order_code       VARCHAR(128)   NULL,
    capitalized_at           TIMESTAMP      NULL,
    version                  BIGINT         NOT NULL DEFAULT 0,
    created_at               TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at               TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_transit_cost_ship_sku UNIQUE (shipment_code, sku_code)
);

CREATE INDEX idx_transit_cost_to ON transfer_in_transit_cost (to_warehouse_code, status);
CREATE INDEX idx_transit_cost_to_order ON transfer_in_transit_cost (transfer_order_code, status);

-- 8. 会计期间主表（第 4 步读写）
CREATE TABLE cost_accounting_period (
    id                         BIGSERIAL      PRIMARY KEY,
    period_key                 VARCHAR(7)     NOT NULL,
    period_start               DATE           NOT NULL,
    period_end                 DATE           NOT NULL,
    status                     VARCHAR(16)    NOT NULL,
    closed_by                  VARCHAR(64)    NULL,
    closed_at                  TIMESTAMP      NULL,
    snapshot_count             INT            NOT NULL DEFAULT 0,
    total_inventory_value_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    version                    BIGINT         NOT NULL DEFAULT 0,
    created_at                 TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                 TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_accounting_period_key UNIQUE (period_key)
);

-- 9. 会计期间期末冻结快照（第 4 步读写）
CREATE TABLE inventory_cost_period_snapshot (
    id                   BIGSERIAL      PRIMARY KEY,
    period_key           VARCHAR(7)     NOT NULL,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    on_hand_qty          INT            NOT NULL,
    total_cost_base      NUMERIC(19, 4) NOT NULL,
    moving_avg_unit_cost NUMERIC(19, 6) NOT NULL,
    last_ledger_seq      BIGINT         NOT NULL,
    projection_epoch     BIGINT         NOT NULL,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_period_snap_key UNIQUE (period_key, warehouse_code, sku_code)
);

-- 10. Audit Side：不可篡改审计日志（Append-Only + SHA-256 哈希链）
CREATE TABLE inventory_cost_audit_log (
    id                   BIGSERIAL      PRIMARY KEY,
    audit_code           VARCHAR(64)    NOT NULL,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    action_type          VARCHAR(32)    NOT NULL,
    adjustment_code      VARCHAR(64)    NULL,
    ledger_id            BIGINT         NULL,
    source_doc_type      VARCHAR(32)    NOT NULL,
    source_doc_code      VARCHAR(128)   NOT NULL,
    before_snapshot_json TEXT           NOT NULL,
    after_snapshot_json  TEXT           NOT NULL,
    delta_qty            INT            NOT NULL,
    delta_cost_base      NUMERIC(19, 4) NOT NULL,
    variance_amount_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    reason_code          VARCHAR(64)    NOT NULL,
    reason_detail        VARCHAR(500)   NOT NULL,
    operator_id          VARCHAR(64)    NOT NULL,
    operator_name        VARCHAR(128)   NULL,
    trace_id             VARCHAR(64)    NULL,
    prev_hash            VARCHAR(64)    NOT NULL,
    record_hash          VARCHAR(64)    NOT NULL,
    created_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_cost_audit_code UNIQUE (audit_code)
);

CREATE INDEX idx_cost_audit_wh_sku ON inventory_cost_audit_log (warehouse_code, sku_code, id ASC);
