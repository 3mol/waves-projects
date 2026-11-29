-- V2：出库单乐观锁版本列（#81）
-- 多实例部署下同一出库单并发确认时，@Version 版本冲突使后提交事务失败（9001 可重试），
-- 与应用层单据锁（AggregateLockRegistry）构成双保险。
ALTER TABLE outbound_order ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
