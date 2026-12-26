# Medusa v2 独立 Docker Compose 部署

基于官方 [`medusajs/dtc-starter`](https://github.com/medusajs/dtc-starter)（Medusa v2，含 Backend + Admin + Next.js Storefront）搭建的独立本地环境，与 Waves 主栈（`deploy/docker-compose.yml`）容器名、网络、卷与端口完全隔离。

## 首次初始化

```bash
chmod +x deploy/medusa/bootstrap.sh deploy/medusa/start.sh deploy/medusa/start-storefront.sh
./deploy/medusa/bootstrap.sh
```

脚本会浅克隆 `medusajs/dtc-starter` 到 `deploy/medusa/src/`（已在 `.gitignore` 中忽略），复制 `.env`，并按官方 Docker 文档更新 `apps/backend/medusa-config.ts`（关闭本地 PG SSL、配置 `redisUrl` 与 Vite HMR）。

## 启动与管理

```bash
# 构建镜像（medusa 与 storefront 共用 waves-medusa:local，仅构建一次）
docker compose -f deploy/medusa/docker-compose.yml build medusa

# 启动服务
docker compose -f deploy/medusa/docker-compose.yml up -d

# 查看状态与日志
docker compose -f deploy/medusa/docker-compose.yml ps
docker compose -f deploy/medusa/docker-compose.yml logs -f medusa storefront

# 停止（保留数据）
docker compose -f deploy/medusa/docker-compose.yml down

# 停止并清空数据库与共享卷
docker compose -f deploy/medusa/docker-compose.yml down -v
```

## 端口与访问地址

| 服务 | 地址 / 端口 | 说明 |
|------|-------------|------|
| Storefront 前台 | http://localhost:8000 | Next.js 商城前台（首次启动自动等待并加载 Publishable API Key） |
| Medusa Admin 后台 | http://localhost:9000/app | 管理员后台 |
| Medusa API / Health | http://localhost:9000/health | 后端健康检查（返回 `OK`） |
| Admin Vite HMR | `localhost:5173` | 后台开发热更新端口 |
| PostgreSQL | `localhost:5433` | `medusa-store`（`postgres` / `postgres`） |
| Redis | `localhost:6380` | 独立 Redis 实例 |

默认管理员账号（首次启动由 `start.sh` 幂等创建）：

- 邮箱：`admin@medusa.local`
- 密码：`supersecret`

## 可选：导入 50 条演示商品

`pnpm medusa db:migrate` 已自动运行 `initial-data-seed.ts`（创建默认区域、销售渠道、库存地点、运费方案、基础商品与 `Default Publishable API Key`）。如需更多演示商品：

```bash
docker compose -f deploy/medusa/docker-compose.yml exec medusa \
  sh -c "cd /server/apps/backend && pnpm medusa exec ./src/scripts/seed-demo-products.ts"
```

## 对接 `waves-order-sync` 拉单联调

1. 登录 http://localhost:9000/app
2. 进入 **Settings -> Secret API Keys** 创建一个 Secret API Key（格式 `sk_...`）
3. 在 Waves 基础数据中确保存在店铺 `MEDUSA`（平台 `INDEPENDENT`），并在商品中心为需要同步的 Medusa SKU（例如 `SWEATSHIRT-S`）建立 `ON_SALE` 刊登
4. 使用覆盖编排切换 `waves-order-sync` 为 Medusa 真实拉单：

```bash
MEDUSA_SECRET_API_KEY="sk_..." \
  docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.medusa-sync.yml up -d waves-order-sync
```

同步器默认每 `15s` 拉取一次（支持 `order_sync_cursor` 游标断点续拉，订单编码格式 `MEDUSA-<medusa_order_id>`，仅拉取 `authorized` / `captured` / `partially_captured` 且未取消的订单）。

> 如不想改动正在运行的 `waves-order-sync` 容器，也可以直接用 `java -jar` 另起一个本地联调实例连向 `localhost:9000`、`localhost:5432/waves_order_sync` 和 `localhost:9092`。
