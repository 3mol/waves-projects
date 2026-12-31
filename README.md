# Waves 电商后台

基于 **Spring Boot + Kotlin** 的模块化电商后台系统：后端采用 **Gradle 9.6.1 单根多模块**（29 个子项目，Maven 已全面退役），聚合为 **8 个常驻部署单元（5 个 GraalVM Native/JVM 双轨 + 3 个 JVM JAR）+ 1 个按需演示服务（`waves-demo`）**；前端是独立的 **React 管理端**。服务间同步调用通过 OpenFeign（`clients/*-client` 契约模块）解耦，跨域及调拨域内跨聚合联动通过 Kafka 领域事件解耦。

默认以 `in-memory` 配置运行，无需外部数据库即可快速启动调试；也可切换至 `db` profile 使用 PostgreSQL 16（7 个独立 database，Spring Data JPA + 多流 Flyway）。

> 快速导航：[快速开始指南](QUICKSTART.md) · [运维与排障手册](docs/runbook.md) · [Native Image 迁移指南](docs/native-image-migration-guide.md) · [产品路线图](docs/roadmap.md) · [项目总结](PROJECT_SUMMARY.md)

## 功能域

### 后端部署单元（8 常驻 + 1 按需）

| 域 | 服务（宿主机/容器端口） | 运行形态 | 聚合子模块 / 核心能力 |
|----|-------------------------|----------|------------------------|
| 网关 | `waves-gateway`（8080/8080） | JVM JAR | 统一入口、会话鉴权转发与 YAML 路由（45 条路由，含 5 条 `/api/ops/*`） |
| 认证 | `waves-auth`（8092/8080） | Native + JVM | 登录/会话（Redis）、RBAC 权限中心、IAM 用户与角色管理 |
| 基础数据 | `waves-base`（8084/8080） | Native + JVM | 字典、店铺、多态 `SecretConfig` 密钥授权、汇率、素材中心（对象存储） |
| 交易 | `waves-trade`（8094/8080） | Native + JVM | 薄壳聚合嵌套子模块 `waves-trade/{goods,order}`：商品中心、SPU 渠道刊登、销售订单、履约单、包裹 |
| 供应链 | `waves-supply-chain`（8095/8080） | Native + JVM | 薄壳聚合嵌套子模块 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`：四量与渠道库存、成本核算、采购、调拨 DDD 三聚合、物流、结算 |
| 连接器 | `waves-connector`（8090/8080，原 `waves-order-sync`） | JVM JAR | `sync-spi` / `sync-platform-{medusa,mock,amazon}` / `sync-app`：拉单、库存上报、回写、刊登回调与密钥同步 |
| 经营统计 | `waves-stats`（8089/8080） | Native + JVM | 消费领域事件构建实时投影（PostgreSQL + Redis），提供经营总览与趋势看板 |
| 任务 | `waves-task`（8091/8080） | JVM JAR | 异步任务中心、注解驱动动态模板导入/导出（本地/S3 对象存储） |
| 演示编排 | `waves-demo`（8093/8093，按需） | JVM JAR | Demo 模式场景编排与数据重置（`deploy/docker-compose.demo.yml` 叠加启动） |

### 共享、契约与测试模块

| 模块 | 类型 | 说明 |
|------|------|------|
| `waves-common` | 共享库 | 实体基类 / `AggregateRoot`、枚举、`ResponseDto`（含 `unwrapOrThrow`）、错误码、`GlobalExceptionHandler`、`DynamicFeignUrlInterceptor`、领域事件、对象存储双驱动底座、`WavesCommonRuntimeHints` |
| `waves-logging-starter` | 共享库 | 结构化日志（`logstash` JSON + `traceId`）、HTTP / Kafka 监听日志自动配置与 `WavesLoggingRuntimeHints` |
| `waves-eventing` | 共享库 | Transactional Outbox、Kafka 事件发布/消费、DLT 死信归档与运维端点（`/api/ops/*`）、`WavesEventingRuntimeHints` |
| `clients/` | 契约目录 | `clients/{base,goods,inventory,logistics,settlement}-client`（5 个 OpenFeign 契约模块；`@FeignClient(name=...)` 保留域服务名，默认回退 URL 指向 `waves-trade:8080` / `waves-supply-chain:8080`） |
| `waves-test` | 测试模块 | 基于 Spring `RestClient` 与 JUnit 5 的 E2E 回归（14 组 `@Tag("integration")` 含 4 组 `@Tag("smoke")` + 3 组 `@Tag("db-smoke")`） |
| `waves-frontend` | 前端工程 | React 19 管理端（独立 pnpm 工程，含 Storybook 调试台） |

## 技术栈

- **后端**：JDK 25（字节码目标保持 21 以兼容 Kotlin 2.1.20）、Kotlin 2.1.20、Spring Boot 3.4.2、Spring Cloud 2024.0.0（Gateway / OpenFeign）、**Gradle 9.6.1**（29 个子项目）
- **GraalVM Native 双轨**：5 个常驻核心单元（`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`）同时保留 `Dockerfile`（JVM）与 `Dockerfile.native`（GraalVM CE 25 `-Os`，容器端口统一 `8080`）。五合一试点实测详见 [`docs/supply-chain-gradle-pilot-report.md`](docs/supply-chain-gradle-pilot-report.md)，完整迁移规范详见 [`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md)。
- **存储**：默认进程内 `ConcurrentHashMap`（`in-memory`）；`db` profile 使用 PostgreSQL 16 + Spring Data JPA + Flyway（7 个独立 database，`ddl-auto=validate`）+ Redis 7（会话与统计缓存）+ RustFS/S3 对象存储（素材中心与任务导出，可选叠加 `deploy/docker-compose.storage.yml`）
- **消息**：Kafka（KRaft 单节点，compose 提供；Transactional Outbox + 3 次重试 + DLT 死信归档与人工重放）
- **前端**：React 19、TypeScript 5.7、Vite 6、TanStack Router / Query / Table、Zod、Tailwind CSS v4、Radix UI / shadcn/ui、`@e965/xlsx`、Vitest + Testing Library、Storybook 8、Biome、pnpm 11（Node 22）
- **可观测性与发布**：Actuator + Micrometer / Prometheus + Grafana + Tempo + Loki + Alloy；GitHub Actions 差异测试（`affected-modules.py` + `jacoco-summary.py`）；GHCR 差异化镜像发布（`release-images.yml` + `merge-helm-image-tags.py` + `sync-images-acr.yml`）；Kubernetes Helm Chart（`deploy/helm/waves/`）+ Flux CD

## 架构

```mermaid
flowchart LR
    FE["前端 :80 / :5173"] --> GW["网关 :8080"]
    GW --> AUTH["认证 waves-auth :8092"]
    GW --> BASE["基础数据 waves-base :8084"]
    GW --> TRADE["交易 waves-trade :8094<br/>(goods + order)"]
    GW --> SC["供应链 waves-supply-chain :8095<br/>(inventory + purchase +<br/>transfer + logistics + settlement)"]
    GW --> CONN["连接器 waves-connector :8090"]
    GW --> STATS["统计 waves-stats :8089"]
    GW --> TK["任务 waves-task :8091"]

    TRADE -->|Feign| BASE
    TRADE -->|Feign| SC
    SC -->|Feign| TRADE
    SC -->|Feign| BASE
    TK -->|"通用导入/导出 REST"| GW

    CONN -. "PlatformOrderReceived /<br/>PlatformProductSynced" .-> TRADE
    BASE -. "ShopSecretConfigChanged" .-> CONN
    TRADE -. "SalesOrderReceivableRequested /<br/>GoodsListingChanged / ..." .-> SC
    SC -. "ShipmentCompleted /<br/>结算与成本事件" .-> SC
    TRADE -. 领域事件投影 .-> STATS
    SC -. 领域事件投影 .-> STATS
```

- **同步调用**：业务服务间同步调用只依赖 `clients/*-client` 模块（OpenFeign）；单体内回环调用（如 `order → goods`、`transfer → inventory`）走 `http://127.0.0.1:8080`，跨服务默认走 Docker 服务域名 `:8080`，运行期可通过 `DynamicFeignUrlInterceptor` 动态覆盖。
- **异步事件**：`waves-common` 定义 `DomainEvent` / `EventPublisher`，`waves-eventing` 提供 Transactional Outbox + Kafka 适配（topic 名为事件类名）。全仓已注册 40 个 `@KafkaListener` 消费者（覆盖交易、供应链、连接器与经营统计）。

### 代表性跨服务与域内事件

| 类别 | 事件示例 | 生产 → 消费 | 用途 |
|------|----------|-------------|------|
| 渠道同步与授权 | `PlatformOrderReceived`、`PlatformProductSynced`、`GoodsPublishRequested`/`Completed`、`ShopSecretConfigChanged` | connector ↔ trade / base | 拉单、商品同步、SPU 刊登回调与店铺密钥实时授权 |
| 履约与库存 | `ShipmentCompleted`、`InventoryAvailableChanged`、`SellableInventoryReportRequested`、`GoodsListingChanged` | trade ↔ supply-chain ↔ connector | 多包裹签收确认入库/箱签收、渠道库存重算与可售上报 |
| 财务与成本 | `SalesOrderReceivableRequested`、`PurchaseInboundSettlementRequested`、`PurchaseReturnSettlementRequested`、`ShipmentFreightSettlementRequested`、`PurchaseCostAdjusted`、`SettlementAdjustmentRequested`、`InventoryCostChanged` | trade / supply-chain → settlement / inventory | 应收应付归集、成本调价与加权平均成本联动 |
| 经营投影 | 上述订单、库存成本、结算、发货与 `TransferCompleted` 等 9 类事件 | trade / supply-chain → stats | 实时投影经营看板指标 |
| 调拨域内三聚合 | `TransferOrderConfirmed`/`Cancelled`、`TransferPlanCancelled` 与 7 类 `TransferFulfillment*` | supply-chain/transfer 域内 | 调拨计划 / 调拨单 / 履约单跨聚合异步联动 |

## 快速开始

### 方式一：Docker Compose（推荐）

前置条件：Docker 24+（含 Compose 插件）。无需前置 `Dockerfile.base` / `Dockerfile.native-base` 或 `maven-settings.xml`，所有后端 Dockerfile 均直接以仓库根为 build context 并利用 Gradle 依赖缓存层构建。

```bash
# 构建全部 9 个服务镜像（8 个常驻后端 + 前端；如需 waves-demo 可附加 waves-demo）
./scripts/docker-build.sh --all
# 也支持增量构建：./scripts/docker-build.sh waves-trade waves-supply-chain / --backend / --frontend / 交互式多选

docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml ps
```

compose 默认启动 Kafka + PostgreSQL + Redis + 可观测性栈（Prometheus / Tempo / Loki / Alloy / Grafana / kafka-exporter）+ 8 个常驻后端 + 前端；7 个持久化服务自动启用 `db` profile（各自独立 PostgreSQL database），`waves-gateway` 启用 `docker` profile，**容器内部端口统一为 `8080`**。

**启用 GraalVM Native Image 双轨（5 个核心服务）**：

```bash
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build
```

按需叠加编排文件：
- **Demo 编排器（`waves-demo:8093`）**：`-f deploy/docker-compose.demo.yml`
- **E2E / `db-smoke`（关闭 `waves-connector` Mock 定时拉单）**：`-f deploy/docker-compose.e2e.yml`
- **本地对象存储（RustFS）**：`-f deploy/docker-compose.storage.yml`
- **Medusa 联调**：`-f deploy/docker-compose.medusa-sync.yml`

访问入口：

| 地址 | 说明 |
|------|------|
| <http://localhost> | 前端管理端（Nginx 托管，`/api/` 反代至网关；默认引导账号 `admin` / `Admin@123456`） |
| <http://localhost:8080> | API 网关 |
| <http://localhost:3000> | Grafana 监控面板（默认账号密码 `admin` / `admin`，预置 Prometheus / Tempo / Loki） |
| <http://localhost:9090> | Prometheus |
| `localhost:5432` / `localhost:6379` / `localhost:9092` | PostgreSQL / Redis / Kafka |

常用运维命令：

```bash
docker compose -f deploy/docker-compose.yml logs -f waves-trade waves-supply-chain
docker compose -f deploy/docker-compose.yml down       # 停止容器（保留数据卷）
docker compose -f deploy/docker-compose.yml down -v    # 停止并清空全部数据卷
```

### 方式二：本地 Gradle（`in-memory`，适合调试）

前置条件：JDK 25（字节码目标自动保持 21）。根 `settings.gradle.kts` 已聚合全部 29 个子项目，无需预装 `~/.m2`。

```bash
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal

# 按依赖顺序在独立终端启动（默认 in-memory）
./gradlew :waves-auth:bootRun              # 8092
./gradlew :waves-base:bootRun              # 8084
./gradlew :waves-trade:bootRun             # 8094（聚合 goods + order）
./gradlew :waves-supply-chain:bootRun      # 8095（聚合 inventory + purchase + transfer + logistics + settlement）
./gradlew :waves-connector:sync-app:bootRun # 8090（需先起 Kafka）
./gradlew :waves-stats:bootRun             # 8089（需先起 Kafka + Redis）
./gradlew :waves-gateway:bootRun           # 8080（统一入口）
./gradlew :waves-task:bootRun              # 8091（按需）
./gradlew :waves-demo:bootRun              # 8093（按需）
```

> 混合调试（异步链路需要 Kafka）：`docker compose -f deploy/docker-compose.kafka.yml up -d`。

健康检查：`curl http://localhost:8094/actuator/health`（其余服务同）。宿主机切换 `db` profile 的完整参数（含 `WAVES_FLYWAY_BASE_DIR` 与 7 库矩阵）见 [运维与排障手册](docs/runbook.md)。

### 方式三：前端开发

前置条件：Node.js 22 + pnpm 11（与 CI 及 `waves-frontend/pnpm-workspace.yaml` 保持一致）。开发服务器默认监听 `127.0.0.1:5173`，并将 `/api` 代理到网关 `:8080`：

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev
```

常用脚本：`pnpm build`、`pnpm build:check`、`pnpm typecheck`、`pnpm lint`、`pnpm format`、`pnpm test`、`pnpm storybook`。

## API 网关

路由配置统一维护在 [`waves-gateway/src/main/resources/application.yml`](waves-gateway/src/main/resources/application.yml)（容器环境对应 [`application-docker.yml`](waves-gateway/src/main/resources/application-docker.yml)），共 **45 条**路由：

| 路径前缀 | 后端部署单元（宿主机 / 容器端口） |
|----------|----------------------------------|
| `/api/auth`、`/api/iam` | `waves-auth`（8092 / 8080） |
| `/api/base`、`/api/ops/waves-base` | `waves-base`（8084 / 8080） |
| `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group`、`/api/sales-order`、`/api/fulfillment-order`、`/api/package`、`/api/ops/waves-trade` | `waves-trade`（8094 / 8080） |
| `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order`、`/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis`、`/api/purchase-cost`、`/api/transfer-plan`、`/api/transfer-order`、`/api/transfer-fulfillment`、`/api/box`、`/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment`、`/api/settlement-order`、`/api/settlement-item`、`/api/payment`、`/api/credit-term`、`/api/reconciliation-statement`、`/api/ops/waves-supply-chain` | `waves-supply-chain`（8095 / 8080） |
| `/api/sync`、`/api/ops/waves-connector` | `waves-connector`（8090 / 8080） |
| `/api/stats`、`/api/ops/waves-stats` | `waves-stats`（8089 / 8080） |
| `/api/task` | `waves-task`（8091 / 8080） |
| `/api/demo` | `waves-demo`（8093 / 8093，按需） |

查看运行时已加载路由（需先开启 `--management.endpoint.gateway.access=read_only`，默认返回 404，详见 [`docs/runbook.md`](docs/runbook.md)）：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

## 测试

1. **后端单元测试、契约测试与 JaCoCo 覆盖率门禁**

   ```bash
   ./gradlew test jacocoTestReport :waves-test:testClasses
   python3 .github/scripts/jacoco-summary.py
   ```

   定向测试示例：

   ```bash
   ./gradlew :waves-trade:test :waves-trade:goods:test :waves-supply-chain:transfer:test
   ./gradlew :waves-trade:nativeCompile -Pnative -PnativeAotProfiles=db
   ```

2. **前端单元测试**

   ```bash
   cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test
   ```

3. **E2E 集成测试与 `db` 冒烟（`waves-test`）**
   - `waves-test` 包含 **14 组** `@Tag("integration")` 套件（其中 4 组同时标注 `@Tag("smoke")`：`GatewayRoutingE2ETest`、`GatewayHappyPathE2ETest`、`AuthRbacE2ETest`、`ObservabilityEventReliabilityE2ETest`）以及 **3 组** `@Tag("db-smoke")` 持久化冒烟测试（7 库 Flyway 历史校验、Kafka DLT 死信净度检查、跨容器重启持久化读写校验）。默认排除 `integration` 与 `db-smoke`，运行前请先启动 compose（推荐叠加 `deploy/docker-compose.e2e.yml` 关闭 `waves-connector` 后台 Mock）：

   ```bash
   ./gradlew :waves-test:test -PtestTags=smoke
   ./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=all
   ./gradlew :waves-test:test -PtestTags=integration
   ./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true
   ```

   支持 `-Duse.gateway=true` 一键经网关 `:8080` 调用全部业务域，也支持 `-Dtrade.url=...`、`-Dsupply-chain.url=...`、`-Dconnector.url=...`、`-Dpg.port=...`、`-Dkafka.bootstrap.servers=...`、`-Dsmoke.phase=seed|verify` 等属性覆盖（详见 [`ServiceUrls.kt`](waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt) 与 [`SmokeConfig.kt`](waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt)）。CI 自动化编排见 [`.github/workflows/e2e.yml`](.github/workflows/e2e.yml)。

4. **CI 差异测试与差异化发布**
   - PR 与主干 push 通过 [`.github/scripts/affected-modules.py`](.github/scripts/affected-modules.py) 解析 `project(":...")` 依赖闭包，仅构建并测试受影响模块并执行 `jacoco-summary.py` 门禁。
   - 推送 `v*` 标签触发 [`.github/workflows/release-images.yml`](.github/workflows/release-images.yml)，按 tag 差异仅重建受影响镜像，并通过 `.github/scripts/merge-helm-image-tags.py` 合并上一版 OCI Helm Chart 基线锁定各服务 `image.tag`。

## 持久化与配置

- **默认 `in-memory`**：各启动单元 `application.properties` / `application.yml` 默认激活 `in-memory`（数据存于 JVM 堆内，重启清空）。
- **`db` profile（7 个独立 database）**：`waves_auth`、`waves_base`、`waves_trade`、`waves_supply_chain`、`waves_connector`、`waves_stats`、`waves_task`；建库脚本在 `db/init/`，各域迁移 SQL 仍保留在 `db/migration/waves-<domain>/V*.sql`，统一 `ddl-auto=validate`。
- **薄壳多流 Flyway**：
  - `waves-trade`：primary 跑 `waves-goods`（`flyway_goods_schema_history`），策略跑 `waves-order`（`flyway_order_schema_history`）。
  - `waves-supply-chain`：primary 跑 `waves-inventory`（`flyway_inventory_schema_history`），策略跑 `purchase` / `transfer` / `logistics` / `settlement` 各自历史表。
  - 7 个领域子模块的 `jar` 任务均排除 `application*.properties`/`yml`，仅由启动薄壳持有单一配置源。
- **配置覆盖与统一容器端口**：容器 / `db` profile 下常驻后端服务统一监听内部端口 **`8080`**（`waves-demo` 为 `8093`），运行期 Feign 地址覆盖经 `DynamicFeignUrlInterceptor` 实现。

## 开发约定

1. **Gradle 直连与 Native 按需门控**：子模块之间通过 `project(":...")` 直连；根 `build.gradle.kts` 仅在显式传 `-Pnative` 或执行 native/Aot 任务时挂载 `graalvm-native` 与 `processAot`。
2. **统一响应、解包与异常**：所有 HTTP 接口返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义；`GlobalExceptionHandler` 自动配置在 `waves-common`，错误码按域分区（`1xxx` 商品、`2xxx` 订单、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`8xxx` 认证/权限、`9001` 并发冲突）。
3. **单据驱动库存**：所有跨模块库存变更通过入库单 / 出库单驱动，严禁直接篡改库存数字。
4. **领域事件边界**：业务代码只注入 `EventPublisher`，禁止直接注入 `KafkaTemplate`；`waves-transfer` 三聚合跨聚合联动异步走 Kafka，禁止同事务双写多聚合。
5. **前端只走网关**：一律经 `/api/*` 访问网关 `:8080`，禁止硬编码后端端口；响应 Zod schema 使用 `.strict()`。

## 设计文档

| 主题 | 文档 |
|------|------|
| 产品路线图与运维 | [`docs/roadmap.md`](docs/roadmap.md)、[`docs/runbook.md`](docs/runbook.md) |
| Gradle 迁移与服务合并 | [`docs/gradle-supply-chain-consolidation-evaluation.md`](docs/gradle-supply-chain-consolidation-evaluation.md)、[`docs/supply-chain-gradle-pilot-report.md`](docs/supply-chain-gradle-pilot-report.md) |
| GraalVM Native Image | [`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md) |
| 认证、可观测性与对象存储 | [`docs/rbac-auth-design.md`](docs/rbac-auth-design.md)、[`docs/observability-and-event-reliability-design.md`](docs/observability-and-event-reliability-design.md)、[`docs/lightweight-object-storage-design.md`](docs/lightweight-object-storage-design.md)、[`docs/demo-mode-design.md`](docs/demo-mode-design.md) |
| 业务域设计 | [`docs/product-center-design.md`](docs/product-center-design.md)、[`docs/inventory-module-design.md`](docs/inventory-module-design.md)、[`docs/purchase-module-design.md`](docs/purchase-module-design.md)、[`docs/order-module-design.md`](docs/order-module-design.md)、[`docs/logistics-module-design.md`](docs/logistics-module-design.md)、[`docs/freight-template-and-buyer-info-design.md`](docs/freight-template-and-buyer-info-design.md)、[`docs/settlement-module-design.md`](docs/settlement-module-design.md) |
| 调拨与任务 | [`docs/transfer-feature-design.md`](docs/transfer-feature-design.md)、[`docs/transfer-ddd/transfer-domain-design.md`](docs/transfer-ddd/transfer-domain-design.md)、[`docs/task-module-design.md`](docs/task-module-design.md)、[`docs/import-export-framework-design.md`](docs/import-export-framework-design.md) |
| 连接器、持久化与契约 | [`docs/order-sync-design.md`](docs/order-sync-design.md)、[`docs/persistence-design.md`](docs/persistence-design.md)、[`docs/postgresql-jpa-flyway-design.md`](docs/postgresql-jpa-flyway-design.md)、[`docs/pagination-design.md`](docs/pagination-design.md)、[`docs/clients-module-consolidation-design.md`](docs/clients-module-consolidation-design.md)、[`docs/kafka-domain-event-design.md`](docs/kafka-domain-event-design.md) |
| 前端与部署 | [`docs/frontend-architecture-design.md`](docs/frontend-architecture-design.md)、[`docs/frontend-two-level-menu.md`](docs/frontend-two-level-menu.md)、[`docs/frontend-missing-endpoints-design.md`](docs/frontend-missing-endpoints-design.md)、[`deploy/helm/waves/README.md`](deploy/helm/waves/README.md)、[`deploy/flux/README.md`](deploy/flux/README.md) |
| 快速上手与总结 | [`QUICKSTART.md`](QUICKSTART.md)、[`PROJECT_SUMMARY.md`](PROJECT_SUMMARY.md)、[`docs/Prometheus-Grafana.md`](docs/Prometheus-Grafana.md) |

## 许可证

MIT License
