-- 为每个持久化部署单元创建受限账号，仅授权自身 database（7 个库）。
-- PostgreSQL 15+ 默认不再给 PUBLIC 授予 schema public 的 CREATE 权限，
-- 因此每个应用账号需要显式授予自身 database 下 schema public 的完整权限。
-- 密码仅用于本地开发；生产环境通过 env / secrets 注入。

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

CREATE USER waves_trade_app WITH PASSWORD 'waves_trade_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_trade TO waves_trade_app;
\c waves_trade
GRANT ALL ON SCHEMA public TO waves_trade_app;
\c waves

CREATE USER waves_supply_chain_app WITH PASSWORD 'waves_supply_chain_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_supply_chain TO waves_supply_chain_app;
\c waves_supply_chain
GRANT ALL ON SCHEMA public TO waves_supply_chain_app;
\c waves

CREATE USER waves_connector_app WITH PASSWORD 'waves_connector_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_connector TO waves_connector_app;
\c waves_connector
GRANT ALL ON SCHEMA public TO waves_connector_app;
\c waves

CREATE USER waves_stats_app WITH PASSWORD 'waves_stats_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_stats TO waves_stats_app;
\c waves_stats
GRANT ALL ON SCHEMA public TO waves_stats_app;
\c waves

CREATE USER waves_task_app WITH PASSWORD 'waves_task_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_task TO waves_task_app;
\c waves_task
GRANT ALL ON SCHEMA public TO waves_task_app;
\c waves
