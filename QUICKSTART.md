# 快速开始指南

本指南用于在本地启动、调用和验证 Waves。完整架构、模块清单和设计文档见 [README.md](./README.md)，本地 `db` 切换、DLT 死信排查与完整故障处理见 [docs/runbook.md](./docs/runbook.md)。

## 📋 前置要求

| 依赖 | 版本 | 用途 |
|------|------|------|
| JDK | 25（字节码目标保持 21 以兼容 Kotlin 2.1.20） | 后端编译与运行（例如 `25.6.5.1-graal`） |
| Gradle | Wrapper `./gradlew`（Gradle 9.6.1，无需本地预装） | 构建与测试全部 29 个后端子项目 |
| Docker | 24+（含 Compose 插件） | 一键启动全系统 / Kafka / PostgreSQL / Redis |
| Node.js | 22 | 前端 |
| pnpm | 11 | 前端包管理 |
| curl、jq | — | 手动调用接口与排障 |

## 🏗️ 架构速览

后端采用 **Gradle 9.6.1 单根多模块**（根 `settings.gradle.kts` 统一聚合 29 个子项目；Maven 已退役），运行态收敛为 **8 个常驻部署单元（5 个 GraalVM Native/JVM 双轨 + 3 个 JVM JAR）+ 1 个按需演示服务（`waves-demo`）**。服务间同步调用走 OpenFeign（`clients/*-client`），跨域联动走 Kafka 领域事件。`waves-frontend` 是独立的 pnpm 工程。

| 部署单元 | 宿主机/容器端口 | 运行形态 | 子模块 / 职责 |
|----------|-----------------|----------|---------------|
| `waves-gateway` | 8080 / 8080 | JVM JAR | 统一入口、会话鉴权转发与 45 条路由 |
| `waves-auth` | 8092 / 8080 | Native + JVM | 登录/会话（Redis）、RBAC 权限中心、IAM |
| `waves-base` | 8084 / 8080 | Native + JVM | 字典、店铺、多态 `SecretConfig`、汇率、素材中心 |
| `waves-trade` | 8094 / 8080 | Native + JVM | 聚合嵌套子模块 `waves-trade/{goods,order}`：商品中心、SPU 刊登、销售订单、履约单、包裹 |
| `waves-supply-chain` | 8095 / 8080 | Native + JVM | 聚合嵌套子模块 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`：库存、采购、调拨、物流、结算 |
| `waves-connector` | 8090 / 8080 | JVM JAR | 原 `waves-order-sync`，含 `sync-spi` / `sync-platform-{medusa,mock,amazon}` / `sync-app` |
| `waves-stats` | 8089 / 8080 | Native + JVM | 经营统计与实时投影看板 |
| `waves-task` | 8091 / 8080 | JVM JAR | 异步任务、注解驱动导入/导出（本地/S3 对象存储） |
| `waves-demo` | 8093 / 8093 | JVM JAR（按需） | Demo 场景编排器 |

支撑模块：`waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/{base,goods,inventory,logistics,settlement}-client`、`waves-test`。

## 🚀 方式一：Docker Compose（推荐）

无需前置 `Dockerfile.base` / `Dockerfile.native-base` 或 `maven-settings.xml`，所有服务 Dockerfile 均直接以仓库根为 build context 构建。

```bash
./scripts/docker-build.sh --all   # 构建 8 个常驻后端 + 前端镜像
docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml ps
```

访问入口：

| 地址 | 说明 |
|------|------|
| <http://localhost> | 前端（Nginx 托管，`/api/` 反代到网关；引导账号 `admin` / `Admin@123456`） |
| <http://localhost:8080> | API 网关 |
| <http://localhost:3000> | Grafana（`admin` / `admin`） |
| <http://localhost:9090> | Prometheus |
| `localhost:5432` / `localhost:6379` / `localhost:9092` | PostgreSQL / Redis / Kafka |

compose 下 7 个持久化部署单元（`auth` / `base` / `trade` / `supply-chain` / `connector` / `stats` / `task`）使用 `db` profile 和各自独立 database（容器内部端口统一 `8080`）；`waves-gateway` 使用 `docker` profile。常用命令：

```bash
# 启用 5 个核心服务的 GraalVM Native Image 双轨覆盖（详见 docs/native-image-migration-guide.md）
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build

# 按需叠加 Demo / E2E / RustFS 对象存储
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml up -d
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.storage.yml up -d

docker compose -f deploy/docker-compose.yml logs -f waves-trade waves-supply-chain
docker compose -f deploy/docker-compose.yml down       # 停止，保留数据卷
docker compose -f deploy/docker-compose.yml down -v    # 停止并清空全部数据卷
```

## 🚀 方式二：本地 Gradle（`in-memory`）

前置：JDK 25。默认 `in-memory` 配置，不需要数据库；子模块之间直接通过 `project(":...")` 依赖。

```bash
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal

# 按依赖顺序在独立终端启动
./gradlew :waves-auth:bootRun               # 8092
./gradlew :waves-base:bootRun               # 8084
./gradlew :waves-trade:bootRun              # 8094
./gradlew :waves-supply-chain:bootRun       # 8095
./gradlew :waves-connector:sync-app:bootRun # 8090（需 Kafka）
./gradlew :waves-stats:bootRun              # 8089（需 Kafka + Redis）
./gradlew :waves-gateway:bootRun            # 8080（统一入口）
./gradlew :waves-task:bootRun               # 8091（按需）
./gradlew :waves-demo:bootRun               # 8093（按需）
```

如需验证 Kafka 异步链路（订单同步、结算事件、调拨签收等），先启动容器化 Kafka：

```bash
docker compose -f deploy/docker-compose.kafka.yml up -d
```

健康检查：`curl http://localhost:8094/actuator/health`（其余服务同）。宿主机切换 `db` profile 的参数与 7 库初始化说明见 [docs/runbook.md](./docs/runbook.md)。

## 🚀 方式三：前端开发

前置：Node 22 + pnpm 11。开发服务器监听 `127.0.0.1:5173`，`/api` 代理到网关 `:8080`：

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev
```

常用脚本：`pnpm build`、`pnpm typecheck`、`pnpm lint`、`pnpm format`、`pnpm test`。

## 🌐 网关访问

网关共 **45 条路由**（定义见 [`waves-gateway/src/main/resources/application.yml`](./waves-gateway/src/main/resources/application.yml)），按路径前缀转发到部署单元：

| 路径前缀 | 部署单元（宿主机端口） |
|----------|------------------------|
| `/api/auth`、`/api/iam` | `waves-auth`（8092） |
| `/api/base`、`/api/ops/waves-base` | `waves-base`（8084） |
| `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group`、`/api/sales-order`、`/api/fulfillment-order`、`/api/package`、`/api/ops/waves-trade` | `waves-trade`（8094） |
| `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order`、`/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis`、`/api/purchase-cost`、`/api/transfer-plan`、`/api/transfer-order`、`/api/transfer-fulfillment`、`/api/box`、`/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment`、`/api/settlement-order`、`/api/settlement-item`、`/api/payment`、`/api/credit-term`、`/api/reconciliation-statement`、`/api/ops/waves-supply-chain` | `waves-supply-chain`（8095） |
| `/api/sync`、`/api/ops/waves-connector` | `waves-connector`（8090） |
| `/api/stats`、`/api/ops/waves-stats` | `waves-stats`（8089） |
| `/api/task` | `waves-task`（8091） |
| `/api/demo` | `waves-demo`（8093，按需） |

查看已加载路由（需先开启 `--management.endpoint.gateway.access=read_only`，默认返回 404，详见 [docs/runbook.md](./docs/runbook.md)）：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

## ✅ 验证

集成测试与冒烟测试统一位于 `waves-test`，默认排除 `integration` 与 `db-smoke` 标签：

```bash
# 先启动全栈 E2E compose（叠加 deploy/docker-compose.e2e.yml 关闭 Mock 定时拉单）
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait \
  kafka waves-postgres waves-redis waves-auth waves-base waves-trade \
  waves-supply-chain waves-connector waves-stats waves-task waves-gateway

# 1. 网关与 RBAC / 可观测性冒烟（4 组 @Tag("smoke")）
./gradlew :waves-test:test -PtestTags=smoke

# 2. db profile 冒烟（7 库 Flyway 历史 + Kafka DLT 净度 + 持久化读写）
./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=all

# 2b. 跨容器重启持久化两段式复读校验（与 .github/workflows/e2e.yml 一致）
./gradlew :waves-test:test -PtestTags=db-smoke \
  --tests '*DatabaseFlywaySmokeTest' --tests '*PersistenceVerifySmokeTest' \
  -Dsmoke.phase=seed -Dsmoke.seed.code=local-1
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml restart \
  waves-auth waves-trade waves-supply-chain waves-gateway
./gradlew :waves-test:test -PtestTags=db-smoke \
  --tests '*PersistenceVerifySmokeTest' --tests '*KafkaDltSmokeTest' \
  -Dsmoke.phase=verify -Dsmoke.seed.code=local-1

# 3. 全量 14 组 E2E 集成测试（直连 / 经网关）
./gradlew :waves-test:test -PtestTags=integration
./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true
```

服务地址与数据库连接可用系统属性覆盖：`-Dtrade.url=...`、`-Dsupply-chain.url=...`、`-Dconnector.url=...`、`-Dpg.port=...`、`-Dkafka.bootstrap.servers=...`（详见 [`ServiceUrls.kt`](./waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt) 与 [`SmokeConfig.kt`](./waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt)）。

### 手动调用示例

以下示例通过网关创建一个最小商品中心链路（开启认证时需先登录获取 `TOKEN`）：

```bash
GW=http://localhost:8080

# 登录获取 Bearer Token（默认引导账号 admin / Admin@123456）
TOKEN=$(curl -fsS -X POST "$GW/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123456"}' | jq -r '.data.token')
AUTH="Authorization: Bearer $TOKEN"

# 分类、SPU → 单品 SKU
curl -s -X POST "$GW/api/category" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"code":"CAT-PHONE","name":"手机"}'
curl -s -X POST "$GW/api/spu" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"spuCode":"SPU-001","name":"测试手机","categoryCode":"CAT-PHONE","brand":"HUAWEI"}'
curl -s -X POST "$GW/api/sku/single" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"spuCode":"SPU-001","skuCode":"SKU-001","name":"P60 Pro 256G 黑色","price":99.99}'

# 查询
curl -s -H "$AUTH" "$GW/api/spu"
curl -s -H "$AUTH" "$GW/api/goods?page=0&size=20"
```

所有接口返回统一的 `ResponseDto<T>`：

```json
{
  "code": 200,
  "message": "success",
  "data": {}
}
```

## 🔍 故障排查

> 更完整的故障速查表、本地 `db` 切换、`waves-task` 出网地址与 Kafka DLT 死信排查清理请见 [docs/runbook.md](./docs/runbook.md)。

### 1. 端口被占用

各服务端口见上方架构表。修改对应启动壳的 `src/main/resources/application.properties` / `application.yml` 中的 `server.port`；使用 compose 时还要同步修改 `deploy/docker-compose.yml` 的端口映射。

### 2. 服务间调用失败

- 按启动顺序先启动 `waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`，再启动 `waves-connector`、`waves-stats`、`waves-gateway`。
- 检查 `DynamicFeignUrlInterceptor` 读取的环境变量/属性：`base.service.url`、`goods.service.url`、`inventory.service.url`、`logistics.service.url`、`settlement.service.url`、`order.service.url`。
- Gradle 多模块直接通过 `project(":...")` 引用 `clients/*-client`，修改契约后直接重新构建/启动受影响服务即可。

### 3. Kafka 连接失败

异步链路（订单同步、结算事件、调拨跨聚合联动、经营统计投影等）依赖 Kafka：

```bash
docker compose -f deploy/docker-compose.kafka.yml up -d
docker compose -f deploy/docker-compose.kafka.yml ps
```

宿主机默认连 `localhost:9092`；容器内部通过 `kafka:29092` 连接。

### 4. 数据重复 / 编码已存在

默认 `in-memory` 数据存在 JVM 堆内，重启即清空；compose 默认启用 `db` profile 持久化到 PostgreSQL，清空数据可执行 `docker compose -f deploy/docker-compose.yml down -v`。`waves-test` 所有 E2E 用例均通过 `TestFixture.code(...)` 添加唯一后缀，支持在持久化 `db` profile 下连续重复运行。

### 5. 网关 404 / 502 / 503

- 确认请求路径使用了上表中的前缀，且目标服务健康。
- compose 中重建了被网关直连的后端容器后，执行 `docker compose -f deploy/docker-compose.yml restart waves-gateway` 刷新缓存的容器 IP。

### 6. 查看日志

```bash
docker compose -f deploy/docker-compose.yml logs -f waves-trade waves-supply-chain
```

本地 Gradle 方式下，日志直接输出在对应 `bootRun` 的终端。

## 📝 下一步

- 阅读 [docs/runbook.md](./docs/runbook.md) 掌握启动顺序、本地 `db` 切换、DLT 死信排查清理与全量 E2E 复跑。
- 阅读 [README.md](./README.md) 了解完整架构、网关路由和开发约定。
- 阅读 [docs/](./docs) 下的模块设计、Gradle 试点报告和 Native Image 迁移指南。
- 前端结构见 [docs/frontend-architecture-design.md](./docs/frontend-architecture-design.md)。

---

如有问题，请查看 [README.md](./README.md) 或提交 Issue。
