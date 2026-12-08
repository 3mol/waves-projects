-- 阶段 3 第 2 站：渠道库存（SKU 级策略覆写、逻辑库存、逻辑流水、可售快照、防抖重算队列）

CREATE TABLE shop_sku_inventory_rule (
    id                      BIGSERIAL PRIMARY KEY,
    shop_code               VARCHAR(64)    NOT NULL,
    sku_code                VARCHAR(64)    NOT NULL,
    mode_override           VARCHAR(32)    NULL,
    exclusive_quota         INT            NULL,
    exclusive_priority      INT            NOT NULL DEFAULT 100,
    share_ratio_override    NUMERIC(5, 4)  NULL,
    safety_stock_override   INT            NULL,
    report_enabled_override BOOLEAN        NULL,
    version                 BIGINT         NOT NULL DEFAULT 0,
    created_at              TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_shop_sku_rule_shop_sku UNIQUE (shop_code, sku_code)
);

CREATE INDEX idx_shop_sku_rule_sku ON shop_sku_inventory_rule (sku_code);

CREATE TABLE logical_inventory (
    id               BIGSERIAL PRIMARY KEY,
    shop_code        VARCHAR(64)   NOT NULL,
    sku_code         VARCHAR(64)   NOT NULL,
    scope_key        VARCHAR(255)  NOT NULL,
    logical_mode     VARCHAR(32)   NOT NULL,
    central_qty      INT           NOT NULL DEFAULT 0,
    allocated_qty    INT           NOT NULL DEFAULT 0,
    ratio_normalized BOOLEAN       NOT NULL DEFAULT FALSE,
    calc_version     BIGINT        NOT NULL DEFAULT 0,
    created_at       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_logical_inventory_shop_sku UNIQUE (shop_code, sku_code)
);

CREATE INDEX idx_logical_inv_sku ON logical_inventory (sku_code);

CREATE TABLE logical_inventory_flow (
    id             BIGSERIAL PRIMARY KEY,
    shop_code      VARCHAR(64)   NOT NULL,
    sku_code       VARCHAR(64)   NOT NULL,
    scope_key      VARCHAR(255)  NOT NULL,
    logical_mode   VARCHAR(32)   NOT NULL,
    qty_before     INT           NOT NULL,
    qty_after      INT           NOT NULL,
    delta          INT           NOT NULL,
    central_qty    INT           NOT NULL,
    trigger_reason VARCHAR(64)   NOT NULL,
    reference_code VARCHAR(128)  NULL,
    created_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_logical_flow_shop_sku ON logical_inventory_flow (shop_code, sku_code, created_at DESC);

CREATE TABLE sellable_inventory_snapshot (
    id                  BIGSERIAL PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    platform_sku        VARCHAR(255)  NOT NULL,
    sku_code            VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    sellable_source     VARCHAR(32)   NOT NULL,
    scope_key           VARCHAR(255)  NOT NULL,
    base_qty            INT           NOT NULL,
    safety_stock        INT           NOT NULL,
    sellable_qty        INT           NOT NULL,
    last_dispatched_qty INT           NULL,
    report_version      BIGINT        NOT NULL DEFAULT 0,
    last_calculated_at  TIMESTAMP     NOT NULL,
    last_dispatched_at  TIMESTAMP     NULL,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sellable_snapshot_shop_platform_sku UNIQUE (shop_code, platform_sku)
);

CREATE INDEX idx_sellable_snap_sku ON sellable_inventory_snapshot (sku_code);

CREATE TABLE sellable_recalc_queue (
    sku_code       VARCHAR(64)   PRIMARY KEY,
    status         VARCHAR(16)   NOT NULL,
    reason         VARCHAR(64)   NOT NULL,
    reference_code VARCHAR(128)  NULL,
    force_report   BOOLEAN       NOT NULL DEFAULT FALSE,
    earliest_at    TIMESTAMP     NOT NULL,
    due_at         TIMESTAMP     NOT NULL,
    version        BIGINT        NOT NULL DEFAULT 1,
    created_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_recalc_queue_pending ON sellable_recalc_queue (status, due_at);
