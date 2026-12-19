-- 阶段 3 第 3 站：多币种同池结算、汇兑损益、账期配置与对账单差异核销

-- 1. 扩展 settlement_item 多币种/本位币/税额/SKU 字段
ALTER TABLE settlement_item
    ADD COLUMN currency_code VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    ADD COLUMN exchange_rate NUMERIC(19, 6) NOT NULL DEFAULT 1.000000,
    ADD COLUMN amount_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN tax_amount    NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN sku_code      VARCHAR(64)    NULL;

UPDATE settlement_item SET amount_base = amount WHERE amount_base = 0 AND amount <> 0;

-- 2. 扩展 settlement_order 多币种/本位币/汇兑损益/账期到期日/乐观锁字段
ALTER TABLE settlement_order
    ADD COLUMN currency_code     VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    ADD COLUMN exchange_rate     NUMERIC(19, 6) NOT NULL DEFAULT 1.000000,
    ADD COLUMN total_amount_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN paid_amount_base  NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN fx_gain_loss_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN due_date          DATE           NULL,
    ADD COLUMN credit_term_code  VARCHAR(64)    NULL,
    ADD COLUMN version           BIGINT         NOT NULL DEFAULT 0;

UPDATE settlement_order SET total_amount_base = total_amount WHERE total_amount_base = 0 AND total_amount <> 0;
UPDATE settlement_order SET paid_amount_base = paid_amount WHERE paid_amount_base = 0 AND paid_amount <> 0;

CREATE INDEX idx_settlement_order_currency_period
    ON settlement_order (direction, counterparty_type, counterparty_code, period_start, period_end, currency_code);

-- 3. 扩展 payment 多币种/实付汇率/本位币/汇兑损益字段
ALTER TABLE payment
    ADD COLUMN currency_code     VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    ADD COLUMN exchange_rate     NUMERIC(19, 6) NOT NULL DEFAULT 1.000000,
    ADD COLUMN amount_base       NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD COLUMN fx_gain_loss_base NUMERIC(19, 4) NOT NULL DEFAULT 0;

UPDATE payment SET amount_base = amount WHERE amount_base = 0 AND amount <> 0;

-- 4. 往来方账期配置表
CREATE TABLE counterparty_credit_term (
    id                BIGSERIAL      PRIMARY KEY,
    term_code         VARCHAR(64)    NOT NULL,
    counterparty_type VARCHAR(32)    NOT NULL,
    counterparty_code VARCHAR(64)    NOT NULL,
    term_type         VARCHAR(32)    NOT NULL,
    net_days          INT            NOT NULL DEFAULT 0,
    cutoff_day        INT            NULL,
    payment_day       INT            NULL,
    default_currency  VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    credit_limit_base NUMERIC(19, 4) NULL,
    status            INT            NOT NULL DEFAULT 1,
    version           BIGINT         NOT NULL DEFAULT 0,
    created_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_credit_term_code UNIQUE (term_code),
    CONSTRAINT uk_credit_term_counterparty UNIQUE (counterparty_type, counterparty_code)
);

-- 5. 对账单主表
CREATE TABLE reconciliation_statement (
    id                    BIGSERIAL      PRIMARY KEY,
    statement_code        VARCHAR(64)    NOT NULL,
    settlement_order_code VARCHAR(64)    NOT NULL,
    direction             VARCHAR(32)    NOT NULL,
    counterparty_type     VARCHAR(32)    NOT NULL,
    counterparty_code     VARCHAR(64)    NOT NULL,
    counterparty_name     VARCHAR(255)   NOT NULL,
    currency_code         VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    period_start          DATE           NOT NULL,
    period_end            DATE           NOT NULL,
    system_amount         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    counterparty_amount   NUMERIC(19, 4) NULL,
    discrepancy_amount    NUMERIC(19, 4) NOT NULL DEFAULT 0,
    status                VARCHAR(32)    NOT NULL,
    sent_at               TIMESTAMP      NULL,
    confirmed_at          TIMESTAMP      NULL,
    confirmed_by          VARCHAR(64)    NULL,
    remark                TEXT           NULL,
    version               BIGINT         NOT NULL DEFAULT 0,
    created_at            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_reconciliation_statement_code UNIQUE (statement_code)
);

CREATE INDEX idx_recon_stmt_order ON reconciliation_statement (settlement_order_code, status);

-- 6. 对账差异明细表
CREATE TABLE reconciliation_discrepancy (
    id                  BIGSERIAL      PRIMARY KEY,
    statement_id        BIGINT         NOT NULL,
    discrepancy_code    VARCHAR(64)    NOT NULL,
    source_code         VARCHAR(64)    NULL,
    discrepancy_type    VARCHAR(32)    NOT NULL,
    system_amount       NUMERIC(19, 4) NOT NULL DEFAULT 0,
    counterparty_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    diff_amount         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    resolution          VARCHAR(32)    NULL,
    resolution_note     VARCHAR(500)   NULL,
    generated_item_code VARCHAR(64)    NULL,
    resolved_by         VARCHAR(64)    NULL,
    resolved_at         TIMESTAMP      NULL,
    created_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_reconciliation_discrepancy_code UNIQUE (discrepancy_code),
    CONSTRAINT fk_recon_discrepancy_stmt FOREIGN KEY (statement_id)
        REFERENCES reconciliation_statement (id) ON DELETE CASCADE
);
