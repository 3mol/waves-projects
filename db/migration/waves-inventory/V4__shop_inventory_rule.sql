-- 店铺库存与可售数量上报规则表（阶段 3 第 1 站 4/4）

CREATE TABLE shop_inventory_rule (
    id                 BIGSERIAL PRIMARY KEY,
    shop_code          VARCHAR(64)    NOT NULL,
    logical_stock_mode VARCHAR(32)    NOT NULL DEFAULT 'DISABLED',
    share_ratio        NUMERIC(5, 4)  NOT NULL DEFAULT 0,
    sellable_source    VARCHAR(32)    NOT NULL DEFAULT 'CENTRAL',
    warehouse_regions  TEXT           NOT NULL DEFAULT '[]',
    warehouse_codes    TEXT           NOT NULL DEFAULT '[]',
    safety_stock       INT            NOT NULL DEFAULT 0,
    report_enabled     BOOLEAN        NOT NULL DEFAULT FALSE,
    version            BIGINT         NOT NULL DEFAULT 0,
    created_at         TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_shop_inventory_rule_shop_code UNIQUE (shop_code)
);
