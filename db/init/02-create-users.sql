-- 为每个业务服务创建受限账号，仅授权自身 database。
-- PostgreSQL 15+ 默认不再给 PUBLIC 授予 schema public 的 CREATE 权限，
-- 因此每个应用账号需要显式授予自身 database 下 schema public 的完整权限，
-- 否则 Flyway 无法创建 flyway_schema_history、JPA 无法建表。
-- 密码仅用于本地开发；生产环境通过 env / secrets 注入。

CREATE USER waves_order_app WITH PASSWORD 'waves_order_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_order TO waves_order_app;
\c waves_order
GRANT ALL ON SCHEMA public TO waves_order_app;
\c waves

-- 预留：其他模块切换到 DB 时取消注释
CREATE USER waves_goods_app WITH PASSWORD 'waves_goods_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_goods TO waves_goods_app;
\c waves_goods
GRANT ALL ON SCHEMA public TO waves_goods_app;
\c waves

CREATE USER waves_purchase_app WITH PASSWORD 'waves_purchase_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_purchase TO waves_purchase_app;
\c waves_purchase
GRANT ALL ON SCHEMA public TO waves_purchase_app;
\c waves

CREATE USER waves_logistics_app WITH PASSWORD 'waves_logistics_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_logistics TO waves_logistics_app;
\c waves_logistics
GRANT ALL ON SCHEMA public TO waves_logistics_app;
\c waves

CREATE USER waves_transfer_app WITH PASSWORD 'waves_transfer_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_transfer TO waves_transfer_app;
\c waves_transfer
GRANT ALL ON SCHEMA public TO waves_transfer_app;
\c waves

CREATE USER waves_settlement_app WITH PASSWORD 'waves_settlement_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_settlement TO waves_settlement_app;
\c waves_settlement
GRANT ALL ON SCHEMA public TO waves_settlement_app;
\c waves

CREATE USER waves_task_app WITH PASSWORD 'waves_task_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_task TO waves_task_app;
\c waves_task
GRANT ALL ON SCHEMA public TO waves_task_app;
\c waves

CREATE USER waves_inventory_app WITH PASSWORD 'waves_inventory_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_inventory TO waves_inventory_app;
\c waves_inventory
GRANT ALL ON SCHEMA public TO waves_inventory_app;
\c waves

CREATE USER waves_auth_app WITH PASSWORD 'waves_auth_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_auth TO waves_auth_app;
\c waves_auth
GRANT ALL ON SCHEMA public TO waves_auth_app;
\c waves

CREATE USER waves_base_app WITH PASSWORD 'waves_base_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_base TO waves_base_app;
\c waves_base
GRANT ALL ON SCHEMA public TO waves_base_app;
\c waves

CREATE USER waves_order_sync_app WITH PASSWORD 'waves_order_sync_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_order_sync TO waves_order_sync_app;
\c waves_order_sync
GRANT ALL ON SCHEMA public TO waves_order_sync_app;
\c waves

CREATE USER waves_stats_app WITH PASSWORD 'waves_stats_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_stats TO waves_stats_app;
\c waves_stats
GRANT ALL ON SCHEMA public TO waves_stats_app;
\c waves
