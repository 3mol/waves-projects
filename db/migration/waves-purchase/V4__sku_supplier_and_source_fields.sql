-- 1688 货源采集 -> 供应商与采购单直连：
-- 1. 扩展 supplier 表记录来源平台、外部会员 ID 与店铺链接
-- 2. 新增 sku_supplier 表绑定 SKU 与供应商（1688 链接、采购价/阶梯价、MOQ、默认供应商）

ALTER TABLE supplier
    ADD COLUMN IF NOT EXISTS source_platform    VARCHAR(32)  NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS external_member_id VARCHAR(128) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS shop_url           TEXT         NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS sku_supplier (
    id                 BIGSERIAL      PRIMARY KEY,
    sku_code           VARCHAR(128)   NOT NULL,
    supplier_code      VARCHAR(128)   NOT NULL,
    source_platform    VARCHAR(32)    NOT NULL DEFAULT '1688',
    source_offer_id    VARCHAR(64)    NOT NULL DEFAULT '',
    source_sku_id      VARCHAR(128)   NOT NULL DEFAULT '',
    source_url         TEXT           NOT NULL DEFAULT '',
    currency_code      VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    unit_price         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    price_tiers_json   JSONB          NOT NULL DEFAULT '[]'::jsonb,
    min_order_quantity INT            NOT NULL DEFAULT 1,
    lead_time_days     INT,
    shipping_fee       NUMERIC(19, 4),
    is_default         BOOLEAN        NOT NULL DEFAULT FALSE,
    status             INTEGER        NOT NULL DEFAULT 1,
    remark             TEXT           NOT NULL DEFAULT '',
    created_at         TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP      NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_sku_supplier_sku_sup UNIQUE (sku_code, supplier_code)
);

CREATE INDEX IF NOT EXISTS idx_sku_supplier_sku_default
    ON sku_supplier (sku_code, is_default);

CREATE INDEX IF NOT EXISTS idx_sku_supplier_supplier
    ON sku_supplier (supplier_code);
