# Waves 电商后台

基于 Spring Boot + Kotlin 的电商后台系统：后端按业务域拆分为 10 个可运行服务，前端是独立的 React 管理端。服务间同步调用使用 OpenFeign（`waves-*-client` 契约模块），跨域联动通过 Kafka 领域事件解耦。

默认以 `in-memory` 配置运行，无需数据库即可启动；也可切换 `db` 配置使用 PostgreSQL 16（JPA + Flyway）。仓库没有根聚合 POM；每个服务独立构建，client 由 `clients/pom.xml` 聚合构建。

## 功能域

| 域 | 服务（端口） | 能力 |
|----|--------------|------|
| 商品 | `waves-goods`（8081） | 分类、属性定义/属性组、SPU、单品/组合 SKU、平台商品 Goods |
| 库存 | `waves-inventory`（8086） | 仓库、可用/锁定/不可用三量库存、入库单/出库单、库存流水 |
| 采购 | `waves-purchase`（8085） | 供应商、采购单、收货单、采购退货、成本分析 |
| 订单 | `waves-order`（8082） | 销售订单、履约单、包裹，及取消时的库存级联 |
| 物流 | `waves-logistics`（8088） | 物流渠道、运费模板/计算、运单与轨迹、多包裹发货 |
| 结算 | `waves-settlement`（8083） | 结算单、结算明细、收付款 |
| 调拨 | `waves-transfer`（8087） | 调拨计划、调拨单、履约单（含箱），发货与签收 |
| 任务 | `waves-task`（8091） | 异步任务、xlsx 导入/导出、后台任务 |
| 订单同步 | `waves-order-sync`（8090） | 外部平台拉单（可插拔同步器）+ Mock |
| 网关 | `waves-gateway`（8080） | 统一入口与路由转发 |

支撑模块：

| 模块 | 类型 | 说明 |
|------|------|------|
| `waves-bom` | BOM | 统一依赖版本（Spring Boot / Cloud / Kotlin 等） |
| `waves-common` | 共享库 | 实体基类、枚举、DTO、错误码、领域事件、Repository 端口 |
| `waves-eventing` | 共享库 | Kafka 事件发布/消费自动配置 |
| `clients/` | 共享库 | Feign 契约与 DTO（`waves-*-client`，goods / inventory / logistics / settlement），每个 client 独立模块与版本 |
| `waves-base` | 共享库 | 基础模块，没有启动类（端口 8084 仅作路由占位） |
| `waves-test` | 测试模块 | 通过真实 HTTP 调用各服务的 E2E 测试 |
| `waves-frontend` | 前端工程 | React 管理端，独立 pnpm 项目（非 Maven 模块） |

## 技术栈

- **后端**：Java 21、Kotlin 2.1.20、Spring Boot 3.4.2、Spring Cloud 2024.0.0（Gateway / OpenFeign）、Maven 3.9
- **存储**：默认进程内 `ConcurrentHashMap`；`db` profile 使用 PostgreSQL 16 + Spring Data JPA + Flyway
- **消息**：Kafka（KRaft 单节点，compose 提供）
- **前端**：React 19、TypeScript、Vite、TanStack Router/Query/Table、Zustand、RHF、Zod、Tailwind v4、shadcn/ui、Biome、pnpm 9
- **监控**：Actuator + Micrometer/Prometheus + Grafana

## 架构

```mermaid
flowchart LR
    FE["前端 :80 / :5173"] --> GW["网关 :8080"]
    GW --> G["商品 :8081"]
    GW --> I["库存 :8086"]
    GW --> P["采购 :8085"]
    GW --> O["订单 :8082"]
    GW --> L["物流 :8088"]
    GW --> TR["调拨 :8087"]
    GW --> SE["结算 :8083"]
    GW --> SY["订单同步 :8090"]
    GW --> TK["任务 :8091"]

    P -->|Feign| G
    P -->|收货/退货 → 出入库单| I
    O -->|Feign| G
    O -->|履约 → 出库单| I
    O -->|包裹交接 → 运单| L
    TR -->|调拨出入库| I
    TR -->|箱 → 运单| L

    SY -. PlatformOrderReceived .-> O
    L -. ShipmentCompleted .-> I
    L -. ShipmentCompleted .-> TR
    P -. 结算请求 .-> SE
    O -. 应收请求 .-> SE
    L -. 运费结算请求 .-> SE
```

- **同步调用**：调用方只依赖目标服务的 `waves-*-client` 模块，通过 Feign 调用，不依赖服务实现。
- **异步事件**：`waves-common` 定义 `DomainEvent` / `EventPublisher`，`waves-eventing` 提供 Kafka 适配；topic 名为事件类名。

| 事件 | 生产 → 消费 | 用途 |
|------|-------------|------|
| `PlatformOrderReceived` | order-sync → order | 平台订单进入订单服务 |
| `ShipmentCompleted` | logistics → inventory / transfer | 多包裹发货完成 → 入库单确认 / 箱签收 |
| `SalesOrderReceivableRequested` | order → settlement | 销售订单应收 |
| `PurchaseInboundSettlementRequested` | purchase → settlement | 采购入库应付 |
| `PurchaseReturnSettlementRequested` | purchase → settlement | 采购退货应收 |
| `ShipmentFreightSettlementRequested` | logistics → settlement | 运费应付 |

## 快速开始

### 方式一：Docker Compose（推荐）

前置：Docker 24+（含 compose 插件）。首次构建前确认 `docker/maven-settings.xml` 存在——`Dockerfile.base` 会复制它，该文件被 gitignore：

```bash
mkdir -p docker
cp ~/.m2/settings.xml docker/maven-settings.xml   # 无需自定义镜像源时可用 echo '<settings/>' > docker/maven-settings.xml
```

构建并启动全部服务（首次约 10–15 分钟）：

```bash
./scripts/docker-build.sh --all   # 先构建 waves-base:local，再构建 11 个镜像
docker compose up -d
docker compose ps
```

入口：

| 地址 | 说明 |
|------|------|
| <http://localhost> | 前端（Nginx，`/api/` 反代到网关） |
| <http://localhost:8080> | API 网关 |
| <http://localhost:3000> | Grafana（admin / admin） |
| <http://localhost:9090> | Prometheus |
| `localhost:5432` / `localhost:9092` | PostgreSQL / Kafka |

compose 下各持久化服务使用 `db` profile 和独立 database；`waves-order-sync` 默认启用 Mock 拉单。常用命令：

```bash
docker compose logs -f waves-goods   # 查看某个服务日志
docker compose down                  # 停止，保留数据卷
docker compose down -v               # 停止并清空数据库/Kafka/监控数据
```

### 方式二：本地 Maven（in-memory，适合调试）

前置：JDK 21、Maven 3.6+（或仓库自带 `./mvnw`，wrapper 3.9.12）。

仓库没有根 POM，先安装共享模块：

```bash
export JAVA_HOME=/path/to/jdk-21

for m in waves-bom waves-common waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done
```

按依赖顺序启动（每个服务一个终端）：

```bash
./mvnw -f waves-goods/pom.xml      spring-boot:run   # 8081
./mvnw -f waves-inventory/pom.xml  spring-boot:run   # 8086
./mvnw -f waves-logistics/pom.xml  spring-boot:run   # 8088
./mvnw -f waves-purchase/pom.xml   spring-boot:run   # 8085
./mvnw -f waves-order/pom.xml      spring-boot:run   # 8082
./mvnw -f waves-transfer/pom.xml   spring-boot:run   # 8087
./mvnw -f waves-settlement/pom.xml spring-boot:run   # 8083
./mvnw -f waves-gateway/pom.xml    spring-boot:run   # 8080（可选）
```

订单同步、结算事件、调拨签收等异步链路需要 Kafka：

```bash
docker compose -f docker-compose.kafka.yml up -d
./mvnw -f waves-order-sync/pom.xml spring-boot:run
```

健康检查：`curl http://localhost:8081/actuator/health`（其余服务同理）。

本地使用 `db` profile 时需自行准备 PostgreSQL，并覆盖 `spring.datasource.*` 与 `spring.flyway.locations`（默认值面向容器内路径），首次上手建议直接用 Docker Compose。

### 方式三：前端开发

前置：Node 20 + pnpm 9.15（与 CI / Dockerfile 锁定的 9.15.0 一致）。开发服务器监听 `127.0.0.1:5173`，`/api` 代理到网关 `:8080`：

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev
```

常用脚本：`pnpm build`、`pnpm typecheck`、`pnpm lint`、`pnpm format`。

## API 网关

网关路由前缀与后端服务对应关系：

| 路径前缀 | 服务 |
|----------|------|
| `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group` | goods（8081） |
| `/api/sales-order`、`/api/fulfillment-order`、`/api/package` | order（8082） |
| `/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis` | purchase（8085） |
| `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order` | inventory（8086） |
| `/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment` | logistics（8088） |
| `/api/transfer-order`、`/api/transfer-plan`、`/api/transfer-fulfillment`、`/api/box` | transfer（8087） |
| `/api/settlement-order`、`/api/settlement-item`、`/api/payment` | settlement（8083） |
| `/api/sync` | order-sync（8090） |
| `/api/task` | task（8091） |
| `/api/base` | base（8084，库形式，无运行实例） |

查看已加载路由：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

主流程可以先用脚本验证（需先启动对应服务）：

```bash
./scripts/happy-path.sh          # 采购 → 入库 → 销售订单 → 履约 → 出库（经网关）
./test-product-center.sh         # 商品中心 API（直连 8081）
./transfer-test.sh               # 调拨链路，会自行启动 Kafka 和所需服务
```

## 测试

单元测试分布在各业务模块，例如：

```bash
./mvnw -f waves-transfer/pom.xml test
./mvnw -f waves-task/pom.xml test
```

集成测试位于 `waves-test`，默认被 `pom.xml` 的 `excludedGroups` 排除；它们通过 HTTP 调用真实服务，覆盖库存/采购/订单/物流/结算/调拨链路（商品作为基础数据）：

```bash
# 先启动 goods、inventory、purchase、order、logistics、settlement、transfer（按上面的顺序），
# 并启动 Kafka（结算 / 签收等异步事件）
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration
```

服务地址可用系统属性覆盖：`-Dgoods.url=... -Dinventory.url=...`（详见 `waves-test/src/test/kotlin/.../ServiceUrls.kt`）。

## 持久化与配置

- **默认 `in-memory`**：各服务 `application.properties` 设置 `spring.profiles.active=in-memory`，数据存在 JVM 堆内，重启即清空。
- **`db`**：各业务服务提供 `application-db.properties`，使用 PostgreSQL + JPA + Flyway；每个持久化服务一个 database（`waves_goods`、`waves_inventory` 等），初始化脚本在 `db/init/`，迁移脚本在 `db/migration/<service>/V*.sql`。`ddl-auto=validate`，schema 只由 Flyway 管理。
- **Spring Profile**：`docker` 仅用于网关，把路由 URI 从 `localhost` 切到容器网络。
- **配置覆盖**：服务间地址（如 `goods.service.url`、`inventory.service.url`）和端口均可通过环境变量或 `-D` 参数覆盖。

## 开发约定

1. **启动顺序**：goods → inventory → logistics → purchase / order / transfer → settlement → gateway。违反顺序会导致 Feign 调用失败。
2. **改 client 模块要重新 install**：`clients/<service>-client` 的 DTO/接口变更后，先 `./mvnw -f clients/<service>-client/pom.xml install -DskipTests`（或 `./mvnw -f clients/pom.xml install -DskipTests` 全部安装），业务模块才能看到新版本。
3. **统一响应与错误码**：所有接口返回 `ResponseDto<T>`（列表分页为 `PageResponse`），业务异常由 `BusinessException` 携带分区错误码（1xxx 商品、2xxx 订单、3xxx 结算、4xxx 采购、5xxx 库存、6xxx 物流）。
4. **单据驱动库存**：库存只通过入库单/出库单变更；履约单创建锁定库存、交接扣减、取消释放。
5. **内存模式无持久化**：集成测试用时间戳 + 随机后缀生成单据编码，避免重复运行撞码。
6. **前端只访问网关**：开发态由 Vite 代理 `/api`，生产态由 Nginx 反代，不在前端写死各服务端口。

## 设计文档

| 主题 | 文档 |
|------|------|
| 路线图 | [`docs/roadmap.md`](docs/roadmap.md) |
| 商品中心 | [`docs/product-center-design.md`](docs/product-center-design.md) |
| 库存 | [`docs/inventory-module-design.md`](docs/inventory-module-design.md) |
| 采购 | [`docs/purchase-module-design.md`](docs/purchase-module-design.md) |
| 订单 | [`docs/order-module-design.md`](docs/order-module-design.md) |
| 物流 | [`docs/logistics-module-design.md`](docs/logistics-module-design.md) |
| 结算 | [`docs/settlement-module-design.md`](docs/settlement-module-design.md) |
| 调拨 | [`docs/transfer-feature-design.md`](docs/transfer-feature-design.md)、[`docs/transfer-ddd/`](docs/transfer-ddd/)（DDD 领域模型：[主文档](docs/transfer-ddd/transfer-domain-design.md) + 计划/调拨单/履约三聚合，已落地） |
| 任务 | [`docs/task-module-design.md`](docs/task-module-design.md) |
| 订单同步 | [`docs/order-sync-design.md`](docs/order-sync-design.md) |
| Client 模块收敛 | [`docs/clients-module-consolidation-design.md`](docs/clients-module-consolidation-design.md) |
| 持久化 | [`docs/persistence-design.md`](docs/persistence-design.md)、[`docs/postgresql-jpa-flyway-design.md`](docs/postgresql-jpa-flyway-design.md) |
| Kafka 事件 | [`docs/kafka-domain-event-design.md`](docs/kafka-domain-event-design.md) |
| 分页 | [`docs/pagination-design.md`](docs/pagination-design.md) |
| 监控 | [`docs/Prometheus-Grafana.md`](docs/Prometheus-Grafana.md) |
| 前端 | [`docs/frontend-architecture-design.md`](docs/frontend-architecture-design.md) |

## 许可证

MIT License
