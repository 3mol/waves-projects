-- 阶段 3 第 4 站：waves-stats 标准化统计事实日志与 4 张预聚合宽表

-- 1. 标准化统计事实日志（ACL 输出的唯一不可变事实源 + 幂等去重 + 重放依据）
CREATE TABLE stats_fact_journal (
    id                BIGSERIAL    PRIMARY KEY,
    event_id          VARCHAR(128) NOT NULL,
    fact_seq          INT          NOT NULL DEFAULT 0,
    fact_type         VARCHAR(32)  NOT NULL,
    schema_version    INT          NOT NULL DEFAULT 1,
    source_topic      VARCHAR(64)  NOT NULL,
    aggregate_id      VARCHAR(128) NOT NULL,
    stat_date         DATE         NOT NULL,
    occurred_at       TIMESTAMP    NOT NULL,
    fact_payload_json TEXT         NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_fact_event_seq UNIQUE (event_id, fact_seq)
);
CREATE INDEX idx_stats_fact_date_type ON stats_fact_journal (stat_date, fact_type);

-- 2. 日度经营总览宽表
CREATE TABLE stats_daily_overview (
    stat_date                 DATE           PRIMARY KEY,
    order_count               INT            NOT NULL DEFAULT 0,
    order_units               INT            NOT NULL DEFAULT 0,
    gmv_estimate_base         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    receivable_base           NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cogs_base                 NUMERIC(19, 4) NOT NULL DEFAULT 0,
    freight_base              NUMERIC(19, 4) NOT NULL DEFAULT 0,
    purchase_in_base          NUMERIC(19, 4) NOT NULL DEFAULT 0,
    purchase_return_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    extra_cost_base           NUMERIC(19, 4) NOT NULL DEFAULT 0,
    price_adjust_base         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cost_adjust_base          NUMERIC(19, 4) NOT NULL DEFAULT 0,
    shipments_completed_count INT            NOT NULL DEFAULT 0,
    transfers_completed_count INT            NOT NULL DEFAULT 0,
    transfer_items_qty        INT            NOT NULL DEFAULT 0,
    updated_at                TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. 日度平台/店铺销售宽表
CREATE TABLE stats_daily_shop_sales (
    id                BIGSERIAL      PRIMARY KEY,
    stat_date         DATE           NOT NULL,
    sales_platform    VARCHAR(32)    NOT NULL,
    shop_code         VARCHAR(64)    NOT NULL,
    order_count       INT            NOT NULL DEFAULT 0,
    order_units       INT            NOT NULL DEFAULT 0,
    gmv_estimate_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    updated_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_shop_date UNIQUE (stat_date, sales_platform, shop_code)
);
CREATE INDEX idx_stats_shop_range ON stats_daily_shop_sales (stat_date, sales_platform);

-- 4. 日度 SKU 销量与成本宽表（显式区分 PLATFORM_SKU 与 SKU）
CREATE TABLE stats_daily_sku_sales (
    id             BIGSERIAL      PRIMARY KEY,
    stat_date      DATE           NOT NULL,
    dimension_type VARCHAR(16)    NOT NULL,
    sku_key        VARCHAR(128)   NOT NULL,
    sales_qty      INT            NOT NULL DEFAULT 0,
    revenue_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cogs_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    adjust_base    NUMERIC(19, 4) NOT NULL DEFAULT 0,
    updated_at     TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_sku_date UNIQUE (stat_date, dimension_type, sku_key)
);
CREATE INDEX idx_stats_sku_dim_date ON stats_daily_sku_sales (dimension_type, stat_date);

-- 5. 全仓存货货值最新物化快照（last_ledger_seq 严格防乱序回退）
CREATE TABLE stats_inventory_valuation_snapshot (
    id                   BIGSERIAL      PRIMARY KEY,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    on_hand_qty          INT            NOT NULL DEFAULT 0,
    total_cost_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    moving_avg_unit_cost NUMERIC(19, 6) NOT NULL DEFAULT 0,
    last_ledger_seq      BIGINT         NOT NULL DEFAULT 0,
    projection_epoch     BIGINT         NOT NULL DEFAULT 1,
    snapshot_version     BIGINT         NOT NULL DEFAULT 0,
    last_event_at        TIMESTAMP      NOT NULL,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_inv_val_wh_sku UNIQUE (warehouse_code, sku_code)
);
