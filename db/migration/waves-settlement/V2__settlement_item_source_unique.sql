-- V2：结算明细按来源幂等（#81）
-- 事件重投/并发消费同一结算事件时，(source_type, source_code) 是幂等键——
-- 原普通索引升级为唯一索引，数据库层兜底「同一来源只允许一条明细」。
-- 历史脏数据说明：开发期基线，若存量存在同来源重复明细，需先人工合并后再执行本脚本。
DROP INDEX IF EXISTS idx_settlement_item_source;
CREATE UNIQUE INDEX uk_settlement_item_source ON settlement_item (source_type, source_code);
