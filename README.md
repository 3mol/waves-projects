# Waves 电商后台

基于 **Spring Boot + Kotlin** 的多服务电商后台系统：后端按业务域拆分为 **10 个可运行服务**，前端是独立的 **React 管理端**（覆盖 7 个业务域与任务中心）。服务间同步调用通过 OpenFeign（`clients/waves-*-client` 契约模块）解耦，跨域及同域跨聚合联动通过 Kafka 领域事件解耦。

默认以 `in-memory` 配置运行，无需外部数据库即可快速启动调试；也可切换至 `db` profile 使用 PostgreSQL 16（Spring Data JPA + Flyway）。仓库无根聚合 POM：共享模块按顺序独立构建，4 个 Feign client 由 `clients/pom.xml` 聚合管理。

> 快速导航：[快速开始指南](QUICKSTART.md) · [运维与排障手册](docs/runbook.md) · [Native Image 迁移指南](docs/native-image-migration-guide.md) · [产品路线图](docs/roadmap.md) · [项目总结](PROJECT_SUMMARY.md)

## 功能域

### 可运行服务（10 个）

| 域 | 服务（端口） | 核心能力 |
|----|--------------|----------|
| 网关 | `waves-gateway`（8080） | 统一入口与 YAML 路由转发（33 条路由） |
| 商品 | `waves-goods`（8081） | 分类、属性定义/属性组、SPU、单品/组合 SKU、平台商品 Goods |
| 订单 | `waves-order`（8082） | 销售订单、履约单、包裹，及取消时的库存级联释放 |
| 结算 | `waves-settlement`（8083） | 结算单、结算明细、收付款（幂等消费结算请求事件） |
| 采购 | `waves-purchase`（8085） | 供应商、采购单、收货单、采购退货、成本分析 |
| 库存 | `waves-inventory`（8086） | 仓库、可用/锁定/在途/不可用四量库存、出入库单、库存流水 |
| 调拨 | `waves-transfer`（8087） | DDD 三聚合（调拨计划 / 调拨单 / 调拨履约单与箱），配额管理、合单装箱、分批交运与签收 |
| 物流 | `waves-logistics`（8088） | 物流渠道、运费模板/计算、运单与轨迹、多包裹发货 |
| 订单同步 | `waves-order-sync`（8090） | 外部平台拉单（可插拔同步器：Mock + Amazon 占位） |
| 任务 | `waves-task`（8091） | 异步任务中心、注解驱动动态模板导入/导出框架（两步式预检查、在线表格校验、行级实时进度与失败行重导、通用分页导出） |

### 支撑与测试模块

| 模块 | 类型 | 说明 |
|------|------|------|
| `waves-bom` | BOM | 统一依赖版本管理（Spring Boot / Cloud / Kotlin 等） |
| `waves-common` | 共享库 | 实体基类 / `AggregateRoot`、枚举、`ResponseDto`（含 `unwrapOrThrow`）、错误码与 `GlobalExceptionHandler` 自动配置、领域事件、`Repository` 端口 |
| `waves-eventing` | 共享库 | Kafka 事件发布（发送结果可观测）/消费自动配置 |
| `clients/` | 契约聚合 | `waves-goods-client`、`waves-inventory-client`、`waves-logistics-client`、`waves-settlement-client`，统一解包与 404 语义 |
| `waves-base` | 共享库 | 基础占位模块，无启动类（端口 8084 仅作路由占位） |
| `waves-test` | 测试模块 | 基于 Spring `RestClient` 与 JUnit 5 的 E2E 集成测试（9 组 `@Tag("integration")` 套件，含 2 组 `@Tag("smoke")` 网关冒烟与路由回归） |
| `waves-frontend` | 前端工程 | React 管理端（7 个业务域 + 任务中心，含 Storybook 调试台），独立 pnpm 工程（非 Maven 模块） |

## 技术栈

- **后端**：JDK 25（字节码目标暂保持 21 以兼容 Kotlin 2.1.20 / Spring Boot 3.4.2）、Kotlin 2.1.20、Spring Boot 3.4.2、Spring Cloud 2024.0.0（Gateway / OpenFeign）、Maven 3.9（wrapper `3.9.12`）
- **演进方向（JVM + Native 双轨）**：本地开发环境保留 JVM JAR；试用与生产环境向 **GraalVM CE 25 Native Image（`-Os`）** 演进。目前 11 个核心业务服务（含 `waves-goods`、`waves-order`、`waves-inventory`、`waves-logistics`、`waves-purchase`、`waves-settlement`、`waves-transfer`、`waves-order-sync`、`waves-base`、`waves-auth`、`waves-stats`）已完成 Native 化，镜像总体积下降约 **34%**、稳态总内存下降约 **81%**（`~5.6 GiB` → `~1.04 GiB`），启动耗时降至 `0.8s – 1.95s`（详见 [`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md)）。
- **存储**：默认进程内 `ConcurrentHashMap`（`in-memory`）；`db` profile 为 PostgreSQL 16 + Spring Data JPA + Flyway（持久化服务独立 database，`ddl-auto=validate`）
- **消息**：Kafka（KRaft 单节点，compose 提供；消费端配置 3 次重试 + DLT 死信兜底）
- **前端**：React 19、TypeScript 5.7、Vite 6、TanStack Router / Query / Table、Zod、Tailwind CSS v4、Radix UI / shadcn/ui、`@e965/xlsx`、Vitest + Testing Library、Storybook 8、Biome、pnpm 11（本地开发、CI 与 Docker 构建统一使用 Node 22 + pnpm 11）
- **监控与 CI**：Actuator + Micrometer / Prometheus + Grafana；GitHub Actions 差异测试 + JaCoCo 覆盖率报告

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
    P -->|"收货/退货 → 出入库单"| I
    O -->|Feign| G
    O -->|"履约 → 出库单"| I
    O -->|"包裹交接 → 运单"| L
    TR -->|"调拨出入库"| I
    TR -->|"履约交运 → 运单"| L
    TK -->|"通用导入/导出 REST"| GW

    SY -. PlatformOrderReceived .-> O
    L -. ShipmentCompleted .-> I
    L -. ShipmentCompleted .-> TR
    P -. 采购结算事件 .-> SE
    O -. 销售应收事件 .-> SE
    L -. 运费结算事件 .-> SE
```

- **同步调用**：业务服务间同步调用只依赖目标服务的 `clients/waves-*-client` 模块（OpenFeign），不直接依赖服务实现；`waves-task` 通用导入/导出通过网关调用业务域 list / save / 批量校验接口，预检查或专用契约按需使用 Feign。
- **异步事件**：`waves-common` 定义 `DomainEvent` / `EventPublisher`，`waves-eventing` 提供 Kafka 适配（topic 名为事件类名）。

### 跨服务领域事件（6 类投产 + 1 类预留）

| 事件 | 生产 → 消费 | 用途 |
|------|-------------|------|
| `PlatformOrderReceived` | order-sync → order | 平台订单进入订单服务并幂等创建销售订单 |
| `ShipmentCompleted` | logistics → inventory / transfer | 多包裹发货完成 → 目标仓入库单确认 / 调拨履约箱签收 |
| `SalesOrderReceivableRequested` | order → settlement | 销售订单发货应收 |
| `PurchaseInboundSettlementRequested` | purchase → settlement | 采购入库应付 |
| `PurchaseReturnSettlementRequested` | purchase → settlement | 采购退货冲减应付/应收 |
| `ShipmentFreightSettlementRequested` | logistics → settlement | 物流运费应付 |
| `TransferCompleted` | transfer → （预留） | 调拨完成事件（预留给未来统计模块 `waves-stats` 等消费） |

> **调拨域内聚合协作事件（10 类）**：`waves-transfer` 按 DDD 拆分为调拨计划、调拨单、调拨履约单三个独立聚合，同服务跨聚合联动统一通过 Kafka 事件异步驱动（避免同事务多聚合双写），包括 `TransferOrderConfirmed`、`TransferOrderCancelled`、`TransferPlanCancelled`，以及 `TransferFulfillmentCreated` / `MemberAdded` / `Dispatched` / `Packed` / `Transported` / `Delivered` / `Cancelled`。详见 [`docs/transfer-ddd/transfer-domain-design.md`](docs/transfer-ddd/transfer-domain-design.md)。

## 快速开始

### 方式一：Docker Compose（推荐）

前置条件：Docker 24+（含 Compose 插件）。首次构建前确认 `deploy/docker/maven-settings.xml` 存在（`deploy/docker/Dockerfile.base` 会复制该文件，已加入 `.gitignore`）：

```bash
mkdir -p deploy/docker
cp ~/.m2/settings.xml deploy/docker/maven-settings.xml   # 无需自定义镜像源时：echo '<settings/>' > deploy/docker/maven-settings.xml
```

构建并启动全部服务（首次构建约 10–15 分钟，后续可通过脚本按服务增量构建）：

```bash
./scripts/docker-build.sh --all   # 先构建共享 waves-base:local，再构建 11 个服务镜像
# 也支持增量构建：./scripts/docker-build.sh waves-goods / --backend / --frontend / 交互式多选
docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml ps
```

compose 编排已配置 `service_healthy` 就绪依赖、`restart: unless-stopped` 与容器内存限制，各持久化服务自动以 `db` profile（各自独立 PostgreSQL database）运行，`waves-order-sync` 默认开启 Mock 拉单。**容器内部端口统一为 `8080`**（宿主机仍映射 `8081–8092` 方便直连调试）。

**试用 / 生产启用 GraalVM Native Image**（11 个核心服务已就绪，不影响默认 JAR 编排）：

```bash
docker build -f deploy/docker/Dockerfile.native-base -t waves-native-base:local .
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build
```

访问入口：

| 地址 | 说明 |
|------|------|
| <http://localhost> | 前端管理端（Nginx 托管，`/api/` 反代至网关） |
| <http://localhost:8080> | API 网关 |
| <http://localhost:3000> | Grafana 监控面板（默认账号密码 `admin` / `admin`） |
| <http://localhost:9090> | Prometheus |
| `localhost:5432` / `localhost:9092` | PostgreSQL / Kafka |

常用运维命令：

```bash
docker compose -f deploy/docker-compose.yml logs -f waves-goods   # 查看指定服务日志
docker compose -f deploy/docker-compose.yml down                  # 停止容器（保留数据卷）
docker compose -f deploy/docker-compose.yml down -v               # 停止并清空数据库/Kafka/监控数据卷
```

### 方式二：本地 Maven（in-memory，适合调试）

前置条件：JDK 21、Maven 3.6+（或使用仓库自带 `./mvnw`）。

仓库没有根 POM，先按依赖顺序安装共享模块到本地 `~/.m2`：

```bash
export JAVA_HOME=/path/to/jdk-21

for m in waves-bom waves-common waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done
```

按依赖顺序启动核心服务（每个服务单独终端）：

```bash
./mvnw -f waves-goods/pom.xml      spring-boot:run   # 8081
./mvnw -f waves-inventory/pom.xml  spring-boot:run   # 8086
./mvnw -f waves-logistics/pom.xml  spring-boot:run   # 8088
./mvnw -f waves-purchase/pom.xml   spring-boot:run   # 8085
./mvnw -f waves-order/pom.xml      spring-boot:run   # 8082
./mvnw -f waves-transfer/pom.xml   spring-boot:run   # 8087
./mvnw -f waves-settlement/pom.xml spring-boot:run   # 8083
./mvnw -f waves-gateway/pom.xml    spring-boot:run   # 8080（统一入口，建议启动）
./mvnw -f waves-task/pom.xml       spring-boot:run   # 8091（按需；通用导入/导出默认经网关 :8080 调用下游）
```

> 调拨域跨聚合联动、结算请求、调拨签收以及订单同步等异步链路依赖 Kafka，混合调试时可仅容器化启动 Kafka：
>
> ```bash
> docker compose -f deploy/docker-compose.kafka.yml up -d
> ./mvnw -f waves-order-sync/pom.xml spring-boot:run   # 8090（按需）
> ```

健康检查：`curl http://localhost:8081/actuator/health`（其余服务同）。本地切换 `db` profile 需先单起 `waves-postgres` 并覆盖 `spring.datasource.*` 与 `spring.flyway.locations`（含工作目录说明），具体命令见 [运维与排障手册](docs/runbook.md)；首次上手建议优先使用方式一。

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

路由配置统一维护在 [`waves-gateway/src/main/resources/application.yml`](waves-gateway/src/main/resources/application.yml)（容器环境对应 [`application-docker.yml`](waves-gateway/src/main/resources/application-docker.yml)），共 33 条路由。各 `/api/{resource}/**` 前缀与后端服务对应如下：

| 路径前缀 | 后端服务（端口） |
|----------|------------------|
| `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group` | `waves-goods`（8081） |
| `/api/sales-order`、`/api/fulfillment-order`、`/api/package` | `waves-order`（8082） |
| `/api/settlement-order`、`/api/settlement-item`、`/api/payment` | `waves-settlement`（8083） |
| `/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis` | `waves-purchase`（8085） |
| `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order` | `waves-inventory`（8086） |
| `/api/transfer-plan`、`/api/transfer-order`、`/api/transfer-fulfillment`、`/api/box` | `waves-transfer`（8087） |
| `/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment` | `waves-logistics`（8088） |
| `/api/sync` | `waves-order-sync`（8090） |
| `/api/task` | `waves-task`（8091） |
| `/api/base` | `waves-base`（8084，共享库占位，无运行实例） |

查看运行时已加载路由（需先开启 `--management.endpoint.gateway.access=read_only`，默认返回 404，详见 [`docs/runbook.md`](docs/runbook.md)）：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

端到端冒烟与全量集成回归统一收敛在 `waves-test`（旧 `.sh` 测试脚本已退役）：

```bash
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke        # 网关路由 + Happy Path 冒烟
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration  # 全量 9 组 E2E 集成测试
```

## 测试

1. **后端单元测试与契约测试**
   - `waves-common`、`waves-eventing`、`clients/*-client`、`waves-goods`、`waves-inventory`、`waves-purchase`、`waves-order`、`waves-settlement`、`waves-transfer`、`waves-task`、`waves-order-sync`、`waves-test` 均已配有单元测试或契约测试（`waves-logistics` 与 `waves-gateway` 待补充）：

   ```bash
   ./mvnw -f waves-transfer/pom.xml test
   ./mvnw -f waves-task/pom.xml install -DexcludedGroups=integration
   ./mvnw -f waves-test/pom.xml test
   ```

2. **前端单元测试**
   - 使用 Vitest + Testing Library（覆盖 API 客户端、Zod 契约、搜索参数、xlsx 解析生成等）：

   ```bash
   cd waves-frontend && pnpm test
   ```

3. **E2E 集成测试与 `db` 冒烟**
   - `waves-test` 包含 9 组 `@Tag("integration")` 集成测试（商品中心、库存、采购、订单、物流、结算、调拨、网关路由回归与网关 Happy Path，其中网关路由回归与 Happy Path 同时标注 `@Tag("smoke")`）以及 3 组 `@Tag("db-smoke")` 持久化冒烟测试（8 库 Flyway 历史校验、Kafka DLT 死信净度检查、跨容器重启持久化读写校验），默认均被 `pom.xml` 的 `excludedGroups` 排除，需先按依赖顺序启动后端服务及 Kafka（compose 模式推荐叠加 `deploy/docker-compose.e2e.yml` 关闭 `waves-order-sync` 后台 Mock）：

   ```bash
   ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke
   ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke
   ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration
   ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration -Duse.gateway=true
   ```

   支持 `-Duse.gateway=true` 一键经网关 `:8080` 调用全部业务域，也支持通过 `-Dgoods.url=...`、`-Dpg.port=...`、`-Dkafka.bootstrap.servers=...`、`-Dsmoke.phase=seed|verify` 与 `-Dsmoke.seed.code=...` 覆盖连接与持久化分阶段校验参数（详见 `waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt` 与 `SmokeConfig.kt`）。GitHub Actions 已配置 [`.github/workflows/e2e.yml`](.github/workflows/e2e.yml)，支持 `workflow_dispatch` 手动一键复跑与每日 `schedule` 自动触发。

4. **CI 差异测试**
   - PR 与主干 push 会通过 [`.github/scripts/affected-modules.py`](.github/scripts/affected-modules.py) 解析模块依赖图，仅构建并测试受本次变更影响的后端模块或前端工程，并生成 JaCoCo 覆盖率汇总报告。

## 持久化与配置

- **默认 `in-memory`**：各服务 `application.properties` 默认激活 `in-memory`（数据存于 JVM 堆内，重启清空）；`waves-goods` 与 `waves-task` 额外提供了 `application-in-memory.properties` 配置。
- **`db` profile**：各持久化服务提供 `application-db.properties`，使用 PostgreSQL 16 + JPA + Flyway；8 个持久化服务各自使用独立 database（`waves_goods`、`waves_inventory` 等），建库脚本在 `db/init/`，迁移脚本在 `db/migration/<service>/V*.sql`，统一 `ddl-auto=validate`。
- **网关 `docker` profile**：位于 `waves-gateway/src/main/resources/application-docker.yml`，将路由目标 URI 切换为容器网络服务名。
- **配置覆盖与统一容器端口**：容器 / `db` profile 下各后端服务统一监听内部端口 **`8080`**，OpenFeign 默认地址统一为 Docker 服务域名 `:8080`（如 `http://waves-goods:8080`）；`waves-common` 提供 `DynamicFeignUrlInterceptor`，可在 Native 与 JVM 运行期通过 `*.service.url` / `*_SERVICE_URL` 环境变量动态覆盖目标地址（方便 Mock 测试）。本地 `in-memory` 开发态保留 `8081–8092` 端口不变。

## 开发约定

1. **启动顺序**：`goods` → `inventory` → `logistics` → `purchase` / `order` / `transfer` → `settlement` → `gateway`；`task`（通用调用经网关）与 `order-sync`（依赖 Kafka）按需启动。
2. **契约变更重装 client**：修改 `clients/<service>-client` 后，先执行 `./mvnw -f clients/<service>-client/pom.xml install -DskipTests`（或安装整个 `clients/pom.xml`），下游模块才能解析到最新契约。
3. **统一响应、解包与异常**：所有 HTTP 接口返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义；`GlobalExceptionHandler` 自动配置已下沉 `waves-common`，`BusinessException` 错误码按域分区（`1xxx` 商品、`2xxx` 订单/履约/包裹、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9xxx` 并发冲突如 `9001` 乐观锁可重试）。
4. **单据驱动库存**：所有跨模块库存变更通过入库单 / 出库单驱动，严禁直接篡改库存数字（履约锁库与出库扣减、调拨发货记目的仓在途、签收在途转可用均通过对应单据流转）。
5. **内存模式编码防撞**：集成测试与调试脚本在 `in-memory` 下建议使用时间戳/随机后缀生成单据编码，避免重跑冲突。
6. **前端只访问网关**：开发态由 Vite 代理 `/api`，生产态由 Nginx 反代 `/api/`，不在前端硬编码后端服务端口。

## 设计文档

| 主题 | 文档 |
|------|------|
| 产品路线图 | [`docs/roadmap.md`](docs/roadmap.md) |
| 运维与排障 | [`docs/runbook.md`](docs/runbook.md) |
| 商品中心 | [`docs/product-center-design.md`](docs/product-center-design.md) |
| 库存 | [`docs/inventory-module-design.md`](docs/inventory-module-design.md) |
| 采购 | [`docs/purchase-module-design.md`](docs/purchase-module-design.md) |
| 订单 | [`docs/order-module-design.md`](docs/order-module-design.md) |
| 物流 | [`docs/logistics-module-design.md`](docs/logistics-module-design.md)、[`docs/freight-template-and-buyer-info-design.md`](docs/freight-template-and-buyer-info-design.md) |
| 结算 | [`docs/settlement-module-design.md`](docs/settlement-module-design.md) |
| 调拨 | [`docs/transfer-feature-design.md`](docs/transfer-feature-design.md)、[`docs/transfer-feature/`](docs/transfer-feature/)、[`docs/transfer-ddd/transfer-domain-design.md`](docs/transfer-ddd/transfer-domain-design.md)（DDD 三聚合已落地） |
| 任务与导入导出 | [`docs/task-module-design.md`](docs/task-module-design.md)、[`docs/import-export-framework-design.md`](docs/import-export-framework-design.md)（Phase A 已落地） |
| 订单同步 | [`docs/order-sync-design.md`](docs/order-sync-design.md) |
| 持久化与分页 | [`docs/persistence-design.md`](docs/persistence-design.md)、[`docs/postgresql-jpa-flyway-design.md`](docs/postgresql-jpa-flyway-design.md)、[`docs/pagination-design.md`](docs/pagination-design.md) |
| 架构与契约 | [`docs/clients-module-consolidation-design.md`](docs/clients-module-consolidation-design.md)、[`docs/kafka-domain-event-design.md`](docs/kafka-domain-event-design.md) |
| 前端设计 | [`docs/frontend-architecture-design.md`](docs/frontend-architecture-design.md)、[`docs/frontend-two-level-menu.md`](docs/frontend-two-level-menu.md)、[`docs/frontend-missing-endpoints-design.md`](docs/frontend-missing-endpoints-design.md) |
| 监控与指南 | [`docs/Prometheus-Grafana.md`](docs/Prometheus-Grafana.md)、[`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md)、[`QUICKSTART.md`](QUICKSTART.md)、[`PROJECT_SUMMARY.md`](PROJECT_SUMMARY.md) |

## 许可证

MIT License
