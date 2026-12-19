-- 阶段 3 第 3 站：汇率主数据（全仓统一汇率事实源，供采购 / 物流 / 结算经 Feign 解析）
-- 语义：1 单位 from_currency = rate 单位 to_currency；同一「币种对 + 生效日期」仅允许一条记录

CREATE TABLE exchange_rate (
    id             BIGSERIAL PRIMARY KEY,
    from_currency  VARCHAR(16)    NOT NULL,
    to_currency    VARCHAR(16)    NOT NULL,
    rate           NUMERIC(19, 6) NOT NULL,
    effective_date DATE           NOT NULL,
    source         VARCHAR(32)    NOT NULL DEFAULT 'MANUAL',
    remark         VARCHAR(255),
    status         INTEGER        NOT NULL DEFAULT 1,
    version        BIGINT         NOT NULL DEFAULT 0,
    created_at     TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMP      NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uk_exchange_rate_pair_date
    ON exchange_rate (from_currency, to_currency, effective_date);

CREATE INDEX idx_exchange_rate_lookup
    ON exchange_rate (from_currency, to_currency, status, effective_date DESC);

-- 预置人民币基准汇率（2026-01-01 起生效），与 in-memory profile 的 BuiltinExchangeRateSeeder 保持同一份数据；
-- ON CONFLICT 依赖 uk_exchange_rate_pair_date，重复执行不报错、不覆盖人工维护过的记录
INSERT INTO exchange_rate (from_currency, to_currency, rate, effective_date, source, status) VALUES
    ('CNY', 'CNY', 1.000000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('USD', 'CNY', 7.200000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('EUR', 'CNY', 7.850000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('GBP', 'CNY', 9.150000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('JPY', 'CNY', 0.048000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('CAD', 'CNY', 5.250000, '2026-01-01', 'SYSTEM_SEED', 1),
    ('AUD', 'CNY', 4.700000, '2026-01-01', 'SYSTEM_SEED', 1)
ON CONFLICT (from_currency, to_currency, effective_date) DO NOTHING;
