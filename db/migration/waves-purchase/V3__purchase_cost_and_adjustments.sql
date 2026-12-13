-- V3（阶段 3 第 3 站 2/6）：采购多币种含税/未税、到仓成本构成、附加费用分摊与事后价差调账。
-- 历史默认兼容：老数据统一回填为 currency_code = CNY、exchange_rate = 1.000000、
-- tax_included = FALSE、tax_rate = 0.0000，行为与升级前完全一致。

-- ========== 1. purchase_order：原币 / 汇率 / 含税口径 / 未税与税额拆分 / 附加费汇总 ==========
ALTER TABLE purchase_order ADD COLUMN currency_code         VARCHAR(16) NOT NULL DEFAULT 'CNY';
ALTER TABLE purchase_order ADD COLUMN exchange_rate         NUMERIC(19, 6) NOT NULL DEFAULT 1.000000;
ALTER TABLE purchase_order ADD COLUMN tax_included          BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE purchase_order ADD COLUMN tax_rate              NUMERIC(7, 4) NOT NULL DEFAULT 0.0000;
ALTER TABLE purchase_order ADD COLUMN goods_amount_excl_tax NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE purchase_order ADD COLUMN tax_amount            NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE purchase_order ADD COLUMN extra_cost_total_base NUMERIC(19, 4) NOT NULL DEFAULT 0;

-- 历史单据均为 CNY 且未配置税率，未税货款即原含税总额
UPDATE purchase_order
   SET goods_amount_excl_tax = total_amount
 WHERE goods_amount_excl_tax = 0
   AND total_amount <> 0;

-- ========== 2. purchase_order_item：未税单价、单位税额、已分摊附加费与到仓单位成本 ==========
ALTER TABLE purchase_order_item ADD COLUMN unit_price_excl_tax        NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE purchase_order_item ADD COLUMN unit_tax_amount            NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE purchase_order_item ADD COLUMN allocated_extra_cost_base  NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE purchase_order_item ADD COLUMN landed_unit_cost_base      NUMERIC(19, 6) NOT NULL DEFAULT 0;

-- 历史单价即未税单价、汇率恒为 1，到仓单位成本 = 未税单价
UPDATE purchase_order_item
   SET unit_price_excl_tax   = unit_price,
       landed_unit_cost_base = unit_price
 WHERE unit_price <> 0
   AND unit_price_excl_tax = 0;

-- ========== 3. receive_order_item：收货时点固化的到仓成本与币种快照 ==========
ALTER TABLE receive_order_item ADD COLUMN unit_goods_cost_base  NUMERIC(19, 6) NOT NULL DEFAULT 0;
ALTER TABLE receive_order_item ADD COLUMN unit_extra_cost_base  NUMERIC(19, 6) NOT NULL DEFAULT 0;
ALTER TABLE receive_order_item ADD COLUMN unit_landed_cost_base NUMERIC(19, 6) NOT NULL DEFAULT 0;
ALTER TABLE receive_order_item ADD COLUMN total_cost_base       NUMERIC(19, 4) NOT NULL DEFAULT 0;
ALTER TABLE receive_order_item ADD COLUMN currency_code         VARCHAR(16) NOT NULL DEFAULT 'CNY';
ALTER TABLE receive_order_item ADD COLUMN exchange_rate         NUMERIC(19, 6) NOT NULL DEFAULT 1.000000;

-- ========== 4. purchase_return：继承自采购单的币种 / 汇率 / 含税口径 ==========
ALTER TABLE purchase_return ADD COLUMN currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY';
ALTER TABLE purchase_return ADD COLUMN exchange_rate NUMERIC(19, 6) NOT NULL DEFAULT 1.000000;
ALTER TABLE purchase_return ADD COLUMN tax_included  BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE purchase_return ADD COLUMN tax_rate      NUMERIC(7, 4) NOT NULL DEFAULT 0.0000;

-- ========== 5. purchase_cost_charge：采购附加费用归集（运费 / 关税 / 保险 / 杂费） ==========
CREATE TABLE purchase_cost_charge (
    id                     BIGSERIAL PRIMARY KEY,
    charge_code            VARCHAR(64) NOT NULL,
    purchase_order_code    VARCHAR(64) NOT NULL,
    receive_order_code     VARCHAR(64),
    cost_item_type         VARCHAR(32) NOT NULL,
    allocation_method      VARCHAR(32) NOT NULL,
    capitalizable          BOOLEAN NOT NULL DEFAULT TRUE,
    currency_code          VARCHAR(16) NOT NULL,
    exchange_rate          NUMERIC(19, 6) NOT NULL,
    amount                 NUMERIC(19, 4) NOT NULL,
    amount_base            NUMERIC(19, 4) NOT NULL,
    counterparty_type      VARCHAR(32) NOT NULL,
    counterparty_code      VARCHAR(64) NOT NULL,
    generate_settlement    BOOLEAN NOT NULL DEFAULT TRUE,
    status                 VARCHAR(32) NOT NULL,
    reversed_charge_code   VARCHAR(64),
    reason                 VARCHAR(255),
    operator_id            VARCHAR(64),
    posted_at              TIMESTAMP,
    version                BIGINT NOT NULL DEFAULT 0,
    created_at             TIMESTAMP NOT NULL,
    updated_at             TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_purchase_cost_charge_code ON purchase_cost_charge (charge_code);
CREATE INDEX idx_pcc_po_code ON purchase_cost_charge (purchase_order_code);
CREATE INDEX idx_pcc_ro_code ON purchase_cost_charge (receive_order_code);

-- ========== 6. purchase_cost_charge_allocation：费用在各 SKU 上的分摊落账明细 ==========
CREATE TABLE purchase_cost_charge_allocation (
    id                   BIGSERIAL PRIMARY KEY,
    charge_id            BIGINT NOT NULL REFERENCES purchase_cost_charge (id) ON DELETE CASCADE,
    sku_code             VARCHAR(64) NOT NULL,
    weight_basis         NUMERIC(19, 4) NOT NULL,
    allocated_amount_base NUMERIC(19, 4) NOT NULL,
    created_at           TIMESTAMP NOT NULL,
    updated_at           TIMESTAMP NOT NULL
);
CREATE INDEX idx_pcc_allocation_charge ON purchase_cost_charge_allocation (charge_id);

-- ========== 7. purchase_price_adjustment：事后价差调账单（红冲 / 蓝减 / 蓝补） ==========
CREATE TABLE purchase_price_adjustment (
    id                    BIGSERIAL PRIMARY KEY,
    adjustment_code       VARCHAR(64) NOT NULL,
    purchase_order_code   VARCHAR(64) NOT NULL,
    receive_order_code    VARCHAR(64) NOT NULL,
    warehouse_code        VARCHAR(64) NOT NULL,
    adjustment_type       VARCHAR(32) NOT NULL,
    snapshot_mode         VARCHAR(32) NOT NULL DEFAULT 'PROSPECTIVE_CURRENT',
    adjust_settlement     BOOLEAN NOT NULL DEFAULT TRUE,
    currency_code         VARCHAR(16) NOT NULL,
    exchange_rate         NUMERIC(19, 6) NOT NULL,
    total_delta_amount    NUMERIC(19, 4) NOT NULL,
    total_delta_cost_base NUMERIC(19, 4) NOT NULL,
    reason_code           VARCHAR(64) NOT NULL,
    reason_detail         VARCHAR(500) NOT NULL,
    status                VARCHAR(32) NOT NULL,
    operator_id           VARCHAR(64),
    posted_at             TIMESTAMP,
    version               BIGINT NOT NULL DEFAULT 0,
    created_at            TIMESTAMP NOT NULL,
    updated_at            TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_purchase_price_adj_code ON purchase_price_adjustment (adjustment_code);
CREATE INDEX idx_ppa_po_code ON purchase_price_adjustment (purchase_order_code);
CREATE INDEX idx_ppa_ro_code ON purchase_price_adjustment (receive_order_code);

-- ========== 8. purchase_price_adjustment_item：调账单明细（按 SKU） ==========
CREATE TABLE purchase_price_adjustment_item (
    id              BIGSERIAL PRIMARY KEY,
    adjustment_id   BIGINT NOT NULL REFERENCES purchase_price_adjustment (id) ON DELETE CASCADE,
    sku_code        VARCHAR(64) NOT NULL,
    original_qty    INTEGER NOT NULL,
    adjust_qty      INTEGER NOT NULL DEFAULT 0,
    delta_unit_price NUMERIC(19, 4),
    delta_amount    NUMERIC(19, 4) NOT NULL,
    delta_cost_base NUMERIC(19, 4) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL
);
CREATE INDEX idx_ppa_item_adjustment ON purchase_price_adjustment_item (adjustment_id);
