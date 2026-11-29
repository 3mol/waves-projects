-- V2：采购三单据聚合根乐观锁版本列（#81）
-- 多实例部署下并发确认/状态推进同一单据或同一采购单时，@Version 版本冲突使
-- 后提交事务失败（9001 可重试），与应用层 confirmLock 构成双保险。
ALTER TABLE purchase_order ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE receive_order ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE purchase_return ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
