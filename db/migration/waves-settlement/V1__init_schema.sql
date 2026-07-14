-- waves-settlement 初始 schema：结算单、结算明细、收付款记录。
-- 字段定义与 waves-settlement/.../entity/*.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

-- ========== settlement_order ==========
CREATE TABLE settlement_order (
    id                    BIGSERIAL       PRIMARY KEY,
    settlement_order_code VARCHAR(64)     NOT NULL,
    direction             VARCHAR(32)     NOT NULL,
    counterparty_type     VARCHAR(32)     NOT NULL,
    counterparty_code     VARCHAR(64)     NOT NULL,
    counterparty_name     VARCHAR(255)    NOT NULL,
    period_start          DATE            NOT NULL,
    period_end            DATE            NOT NULL,
    total_amount          NUMERIC(19, 4)  NOT NULL,
    paid_amount           NUMERIC(19, 4)  NOT NULL,
    status                VARCHAR(32)     NOT NULL,
    remark                TEXT,
    confirmed_at          TIMESTAMP,
    reconciled_at         TIMESTAMP,
    closed_at             TIMESTAMP,
    created_at            TIMESTAMP       NOT NULL,
    updated_at            TIMESTAMP       NOT NULL
);
CREATE UNIQUE INDEX idx_settlement_order_code ON settlement_order (settlement_order_code);
CREATE INDEX idx_settlement_order_counterparty ON settlement_order (counterparty_type, counterparty_code);

-- ========== settlement_item ==========
-- settlement_order_id 可空：明细可独立存在（待结算），被结算单吸收后回填。
-- settlement_order_code 为冗余的 String 字段，由服务层显式维护，用于 findUnbilled 查询。
CREATE TABLE settlement_item (
    id                    BIGSERIAL       PRIMARY KEY,
    settlement_order_id   BIGINT,
    item_code             VARCHAR(64)     NOT NULL,
    direction             VARCHAR(32)     NOT NULL,
    counterparty_type     VARCHAR(32)     NOT NULL,
    counterparty_code     VARCHAR(64)     NOT NULL,
    source_type           VARCHAR(32)     NOT NULL,
    source_code           VARCHAR(64)     NOT NULL,
    amount                NUMERIC(19, 4)  NOT NULL,
    quantity              NUMERIC(19, 4),
    unit_price            NUMERIC(19, 4),
    remark                TEXT,
    settlement_order_code VARCHAR(64),
    billed_at             TIMESTAMP       NOT NULL,
    created_at            TIMESTAMP       NOT NULL,
    updated_at            TIMESTAMP       NOT NULL,
    CONSTRAINT fk_settlement_item_settlement_order
        FOREIGN KEY (settlement_order_id) REFERENCES settlement_order (id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX idx_settlement_item_code ON settlement_item (item_code);
CREATE INDEX idx_settlement_item_source   ON settlement_item (source_type, source_code);
CREATE INDEX idx_settlement_item_unbilled ON settlement_item (direction, counterparty_type, counterparty_code);
CREATE INDEX idx_settlement_item_order    ON settlement_item (settlement_order_id);

-- ========== payment ==========
-- settlement_order_id 可空：收付款通过自身 repository 持久化，被结算单引用后回填 FK。
CREATE TABLE payment (
    id                    BIGSERIAL       PRIMARY KEY,
    settlement_order_id   BIGINT,
    payment_code          VARCHAR(64)     NOT NULL,
    settlement_order_code VARCHAR(64)     NOT NULL,
    direction             VARCHAR(32)     NOT NULL,
    amount                NUMERIC(19, 4)  NOT NULL,
    paid_at               TIMESTAMP       NOT NULL,
    channel               VARCHAR(32)     NOT NULL,
    voucher_no            VARCHAR(128),
    remark                TEXT,
    created_at            TIMESTAMP       NOT NULL,
    updated_at            TIMESTAMP       NOT NULL,
    CONSTRAINT fk_payment_settlement_order
        FOREIGN KEY (settlement_order_id) REFERENCES settlement_order (id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX idx_payment_code  ON payment (payment_code);
CREATE INDEX idx_payment_order        ON payment (settlement_order_code);
CREATE INDEX idx_payment_order_fk     ON payment (settlement_order_id);
