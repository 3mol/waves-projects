-- 创建各持久化部署单元的独立 database（7 个库）。
-- 此脚本由 Postgres 容器首次启动时（数据卷为空）自动执行。

CREATE DATABASE waves_auth;
CREATE DATABASE waves_base;
CREATE DATABASE waves_trade;
CREATE DATABASE waves_supply_chain;
CREATE DATABASE waves_connector;
CREATE DATABASE waves_stats;
CREATE DATABASE waves_task;
