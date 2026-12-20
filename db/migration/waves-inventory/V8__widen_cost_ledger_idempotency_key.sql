-- 阶段 3 第 3 站 E2E 热修：放宽成本台账幂等键列宽，避免长单据编码 + SKU 拼接溢出 VARCHAR(128)
ALTER TABLE inventory_cost_ledger
    ALTER COLUMN idempotency_key TYPE VARCHAR(256);
