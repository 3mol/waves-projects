-- 采购草稿池（临时合单池）：销售订单自动/手工并入同供应商 OPEN 临时单，确认时核查全仓可用库存后转正式采购单
-- 兼容 PostgreSQL 16 与 H2 PostgreSQL 模式（不使用 PG 专有部分索引）

CREATE TABLE IF NOT EXISTS purchase_draft_pool (
    id                            BIGSERIAL    PRIMARY KEY,
    version                       BIGINT       NOT NULL DEFAULT 0,
    draft_code                    VARCHAR(64)  NOT NULL UNIQUE,
    supplier_code                 VARCHAR(128) NOT NULL,
    currency_code                 VARCHAR(16)  NOT NULL DEFAULT 'CNY',
    status                        VARCHAR(32)  NOT NULL DEFAULT 'OPEN',
    converted_purchase_order_code VARCHAR(128),
    converted_at                  TIMESTAMP,
    remark                        TEXT         NOT NULL DEFAULT '',
    created_at                    TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at                    TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pdp_supplier_currency_status
    ON purchase_draft_pool (supplier_code, currency_code, status);

CREATE INDEX IF NOT EXISTS idx_pdp_status_updated
    ON purchase_draft_pool (status, updated_at);

CREATE TABLE IF NOT EXISTS purchase_draft_pool_item (
    id                 BIGSERIAL      PRIMARY KEY,
    draft_pool_id      BIGINT         NOT NULL REFERENCES purchase_draft_pool(id) ON DELETE CASCADE,
    sku_code           VARCHAR(128)   NOT NULL,
    demand_quantity    INT            NOT NULL DEFAULT 0,
    planned_quantity   INT            NOT NULL DEFAULT 0,
    unit_price         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    min_order_quantity INT            NOT NULL DEFAULT 1,
    source_url         TEXT           NOT NULL DEFAULT '',
    created_at         TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP      NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_pdp_item_pool_sku UNIQUE (draft_pool_id, sku_code)
);

CREATE TABLE IF NOT EXISTS purchase_draft_pool_source (
    id            BIGSERIAL    PRIMARY KEY,
    draft_pool_id BIGINT       NOT NULL REFERENCES purchase_draft_pool(id) ON DELETE CASCADE,
    source_type   VARCHAR(32)  NOT NULL DEFAULT 'SALES_ORDER',
    source_code   VARCHAR(128) NOT NULL,
    sku_code      VARCHAR(128) NOT NULL,
    quantity      INT          NOT NULL,
    status        VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMP    NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_pdp_source_order_sku UNIQUE (source_type, source_code, sku_code)
);

CREATE INDEX IF NOT EXISTS idx_pdp_source_pool
    ON purchase_draft_pool_source (draft_pool_id);

CREATE INDEX IF NOT EXISTS idx_pdp_source_code
    ON purchase_draft_pool_source (source_type, source_code);
