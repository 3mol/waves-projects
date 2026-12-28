# Medusa v2 独立 Docker Compose 部署

直接拉取独立仓库 [`3mol/medusa-dtc-starter`](https://github.com/3mol/medusa-dtc-starter) 通过 GitHub Actions 自动构建发布的 GHCR 预构建镜像（`ghcr.io/3mol/medusa-dtc-starter:latest`），**无需 clone 源码、无需 bootstrap 脚本、无需本地构建**，且与 Waves 主栈（`deploy/docker-compose.yml`）容器名、网络、卷与端口完全隔离。

## 启动与管理

```bash
# 直接拉取镜像并启动
docker compose -f deploy/medusa/docker-compose.yml up -d

# 更新到最新镜像
docker compose -f deploy/medusa/docker-compose.yml pull && \
  docker compose -f deploy/medusa/docker-compose.yml up -d

# 查看状态与日志
docker compose -f deploy/medusa/docker-compose.yml ps
docker compose -f deploy/medusa/docker-compose.yml logs -f medusa storefront

# 停止（保留数据）
docker compose -f deploy/medusa/docker-compose.yml down

# 停止并清空数据库与共享卷
docker compose -f deploy/medusa/docker-compose.yml down -v
```

> 可通过环境变量 `MEDUSA_IMAGE` 指定固定版本（例如 `ghcr.io/3mol/medusa-dtc-starter:sha-xxxxxxx`）。

## 端口与访问地址

| 服务 | 地址 / 端口 | 说明 |
|------|-------------|------|
| Storefront 前台 | http://localhost:8000 | Next.js 商城前台（启动自动等待并加载 Publishable API Key） |
| Medusa Admin 后台 | http://localhost:9000/app | 管理员后台 |
| Medusa API / Health | http://localhost:9000/health | 后端健康检查（返回 `OK`） |
| Admin Vite HMR | `localhost:5173` | 后台开发热更新端口 |
| PostgreSQL | `localhost:5433` | `medusa-store`（`postgres` / `postgres`） |
| Redis | `localhost:6380` | 独立 Redis 实例 |

默认管理员账号（可通过环境变量 `MEDUSA_ADMIN_EMAIL` / `MEDUSA_ADMIN_PASSWORD` 覆盖）：

- 邮箱：`admin@medusa.local`
- 密码：`supersecret`

## 可选：导入 50 条演示商品

镜像首次启动执行 `pnpm medusa db:migrate` 时已自动运行 `initial-data-seed.ts`（创建默认区域、销售渠道、库存地点、运费方案、基础商品与 `Default Publishable API Key`）。如需更多演示商品：

```bash
docker compose -f deploy/medusa/docker-compose.yml exec medusa \
  sh -c "cd /server/apps/backend && pnpm medusa exec ./src/scripts/seed-demo-products.ts"
```

## 对接 `waves-order-sync` 全闭环联调（5 大能力）

1. 登录 http://localhost:9000/app
2. 进入 **Settings -> Secret API Keys** 创建一个 Secret API Key（格式 `sk_...`）
3. 在 Waves 前端进入 **基础数据 -> 店铺管理（`/base/shops`）**，创建或编辑店铺 `MEDUSA`（平台 `INDEPENDENT`）
4. 在店铺「授权配置」（`SecretConfig`）中：
   - 打开 **授权开关**
   - 凭证类型选择 **Medusa**（支持表单模式直接填写 `Secret API Key`，或切换 JSON 模式粘贴 `{"type":"MEDUSA","secretApiKey":"sk_..."}`）
   - 保存后，`waves-base` 会通过 Kafka（`ShopSecretConfigChanged`）实时同步至 `waves-order-sync` 并立即生效；**关闭授权开关后同步立即停止，无需修改配置文件或重启服务**。

### 可选：环境变量静态兜底（`deploy/docker-compose.medusa-sync.yml`）

若未在店铺管理中配置 `MedusaPlatformSecret`，仍可通过覆盖编排沿用静态环境变量配置：

```bash
MEDUSA_SECRET_API_KEY="sk_..." \
  docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.medusa-sync.yml up -d waves-order-sync
```

### 关键环境变量（`deploy/docker-compose.medusa-sync.yml`）

| 变量 | 默认值 | 说明 |
|------|--------|------|
| `WAVES_SYNC_MEDUSA_ENABLED` | `true` | 总开关 |
| `WAVES_SYNC_MEDUSA_BASE_URL` | `http://host.docker.internal:9000` | Medusa Admin API 地址 |
| `WAVES_SYNC_MEDUSA_API_KEY` | 必填 | Medusa Secret API Key |
| `WAVES_SYNC_MEDUSA_SHOP_CODE` | `MEDUSA` | 店铺编码（与 `WAVESSHOP` 严格隔离） |
| `WAVES_SYNC_MEDUSA_PRODUCT_SYNC_ENABLED` | `true` | 商品增量拉取（每 `60s`）并持久化 `inventory_sync_meta JSONB` |
| `WAVES_SYNC_MEDUSA_INVENTORY_PUSH_ENABLED` | `true` | 可售库存热路径直推（缺失/`404` 自动冷路径回源修复） |
| `WAVES_SYNC_MEDUSA_INVENTORY_MODE` | `DIRECT_STOCKED` | `DIRECT_STOCKED`（防超卖优先）或 `ALIGN_AVAILABLE`（叠加预留量） |
| `WAVES_SYNC_MEDUSA_LOCATION_ID` | 空（自动探测） | 指定 Medusa Stock Location ID |
| `WAVES_SYNC_MEDUSA_TRACKING_PUSH_ENABLED` | `true` | 物流跟踪号两步幂等回写（`fulfillments` → `shipments`） |
| `WAVES_SYNC_MEDUSA_TRACKING_URL_TEMPLATE` | 空 | 可选跟踪链接模板，如 `https://track.example/{channelCode}/{trackingNo}` |
| `WAVES_SYNC_MEDUSA_CANCEL_PUSH_ENABLED` | `true` | 取消订单同步回写（已取消幂等、已发货拦截） |

### 控制台与异常订单闭环

- **订单拉取**：默认每 `15s` 拉取一次，原文留存 `external_order_document (JSONB)`，仅投递 `authorized` / `captured` / `partially_captured` 且未取消订单。
- **未匹配商品异常订单**：订单先到而商品未绑定/未上架时，落库为 `ABNORMAL(SKU_UNMATCHED)` 并异步发出 `SalesOrderSkuMissing`（60s 冷却防抖按需补拉）；绑定内部 SKU 上架后经 `GoodsListingChanged` 自动解锁回 `PENDING`，也可在订单详情页点击「重新匹配商品」。
- **5-Tab 渠道集成中枢控制台**：访问 `/orders/sync` 查看 5 项适配器能力状态、订单/商品原始 `JSONB` 报文预览与单条/批量离线重放、可售库存上报台账、物流跟踪号回写重试及取消订单回写重试。
