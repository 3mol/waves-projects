-- 创建各业务服务的独立 database。
-- 此脚本由 Postgres 容器首次启动时（数据卷为空）自动执行。
-- 新增业务服务上线 DB 时，按相同模板追加一行即可。

CREATE DATABASE waves_order;
CREATE DATABASE waves_goods;
CREATE DATABASE waves_purchase;
CREATE DATABASE waves_logistics;
CREATE DATABASE waves_transfer;
CREATE DATABASE waves_inventory;
CREATE DATABASE waves_settlement;
CREATE DATABASE waves_task;
CREATE DATABASE waves_auth;
CREATE DATABASE waves_base;
CREATE DATABASE waves_order_sync;
CREATE DATABASE waves_stats;
