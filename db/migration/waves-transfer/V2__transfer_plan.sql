-- 调拨域 DDD 改造第 1 步（#42）：调拨计划聚合 + 调拨单预留计划编码。
-- 表结构对应 waves-transfer/.../entity/TransferPlan.kt 与 TransferOrder.kt 的 JPA 注解。
-- 按全新项目处理，无存量数据迁移。

-- ========== transfer_plan ==========
CREATE TABLE transfer_plan (
    id                BIGSERIAL   PRIMARY KEY,
    transfer_plan_code VARCHAR(64) NOT NULL,
    status            VARCHAR(32) NOT NULL,
    remark            TEXT,
    version           BIGINT      NOT NULL,
    created_at        TIMESTAMP   NOT NULL,
    updated_at        TIMESTAMP   NOT NULL
);
CREATE UNIQUE INDEX idx_transfer_plan_code ON transfer_plan (transfer_plan_code);

-- ========== quota_batch（分货批次：导入幂等键全局唯一） ==========
CREATE TABLE quota_batch (
    id               BIGSERIAL   PRIMARY KEY,
    transfer_plan_id BIGINT      NOT NULL,
    batch_code       VARCHAR(64) NOT NULL,
    batch_sequence   INTEGER     NOT NULL,
    import_task_code VARCHAR(64) NOT NULL,
    created_at       TIMESTAMP   NOT NULL,
    updated_at       TIMESTAMP   NOT NULL,
    CONSTRAINT fk_quota_batch_transfer_plan
        FOREIGN KEY (transfer_plan_id) REFERENCES transfer_plan (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_quota_batch_code         ON quota_batch (batch_code);
CREATE UNIQUE INDEX idx_quota_batch_import_task ON quota_batch (import_task_code);
CREATE INDEX        idx_quota_batch_plan        ON quota_batch (transfer_plan_id);

-- ========== quota_batch_line（额度行值对象子表） ==========
CREATE TABLE quota_batch_line (
    id                BIGSERIAL   PRIMARY KEY,
    quota_batch_id    BIGINT      NOT NULL,
    to_warehouse_code VARCHAR(32) NOT NULL,
    sku_code          VARCHAR(64) NOT NULL,
    quantity          INTEGER     NOT NULL,
    created_at        TIMESTAMP   NOT NULL,
    updated_at        TIMESTAMP   NOT NULL,
    CONSTRAINT fk_quota_batch_line_quota_batch
        FOREIGN KEY (quota_batch_id) REFERENCES quota_batch (id) ON DELETE CASCADE
);
CREATE INDEX idx_quota_batch_line_batch ON quota_batch_line (quota_batch_id);
CREATE INDEX idx_quota_batch_line_key   ON quota_batch_line (to_warehouse_code, sku_code);

-- ========== transfer_order：预留计划编码（confirm 额度校验第 2 步接入） ==========
ALTER TABLE transfer_order ADD COLUMN transfer_plan_code VARCHAR(64);
CREATE INDEX idx_transfer_order_plan ON transfer_order (transfer_plan_code);
