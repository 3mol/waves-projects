# AGENTS.md

This file provides guidance to AI coding agents (Claude Code, Antigravity, Codex, Cursor, etc.) when working in this repository. `CLAUDE.md` imports this file via `@AGENTS.md`.

## Project Overview

**Waves** 是基于 Spring Boot + Kotlin 的电商后台系统：后端按业务域拆分为 **10 个可运行服务**，前端是独立的 React 管理端（覆盖 7 个业务域 + 任务中心）。服务间同步调用走 OpenFeign（`clients/waves-*-client` 契约模块），跨域及同域跨聚合联动通过 Kafka 领域事件解耦。

- **Java**: 21（必须，见下方 `JAVA_HOME` 前置要求）
- **Kotlin**: 2.1.20（版本由 `waves-bom` 统一管理）
- **Spring Boot**: 3.4.2 / **Spring Cloud**: 2024.0.0（Gateway / OpenFeign）
- **构建**: Maven 3.6+，或仓库自带 `./mvnw`（wrapper 3.9.12）
- **存储**: 默认 `in-memory`（进程内 `ConcurrentHashMap`）；`db` profile = PostgreSQL 16 + Spring Data JPA + Flyway（Docker Compose 默认使用 `db`）
- **消息**: Kafka（KRaft 单节点，compose 提供）
- **前端**: 独立 pnpm 工程（`waves-frontend/`，非 Maven 模块，覆盖 7 个业务域 + 任务中心；本地研发与 CI 为 Node 22 + pnpm 11，Docker 构建阶段当前使用 Node 20 + pnpm 9.15；技术栈与依赖清单以 `waves-frontend/package.json` 为准）

## Module Structure

**仓库没有根聚合 POM（根目录无 `pom.xml`）**——每个模块用自己的 POM 独立构建，`clients/pom.xml` 只聚合 4 个 client。构建任何业务模块前，必须先按序 install 共享模块（见 Build 一节）。

### 可运行服务（10 个）

| 服务 | 端口 | 业务域 |
|------|------|--------|
| `waves-gateway` | 8080 | API 网关（Spring Cloud Gateway，YAML 维护 33 条路由） |
| `waves-goods` | 8081 | 商品中心：分类、属性定义/属性组、SPU、单品/组合 SKU、平台商品 |
| `waves-order` | 8082 | 销售订单、履约单、包裹，及取消时的库存级联释放 |
| `waves-settlement` | 8083 | 结算单、结算明细、收付款（幂等消费 4 类结算请求事件） |
| `waves-purchase` | 8085 | 供应商、采购单、收货单、采购退货、成本分析 |
| `waves-inventory` | 8086 | 仓库、可用/锁定/在途/不可用四量库存、出入库单、库存流水 |
| `waves-transfer` | 8087 | DDD 三聚合（调拨计划 / 调拨单 / 调拨履约单与箱），配额管理、合单装箱、分批交运与签收 |
| `waves-logistics` | 8088 | 物流渠道、运费模板/计算、运单与轨迹、多包裹发货 |
| `waves-order-sync` | 8090 | 外部平台拉单（可插拔同步器：Mock + Amazon 占位） |
| `waves-task` | 8091 | 异步任务中心、注解驱动动态模板导入/导出框架（两步式预检查、在线表格校验、行级进度与失败行重导、通用分页导出） |

`waves-base`（8084 仅作路由占位）是无启动类的共享库，不可运行。

### 支撑模块

| 模块 | 说明 |
|------|------|
| `waves-bom` | 统一依赖版本（Spring Boot / Cloud / Kotlin 等） |
| `waves-common` | 实体基类 / `AggregateRoot`、枚举、`ResponseDto`（含 `unwrapOrThrow`）、错误码与 `GlobalExceptionHandler` 自动配置、领域事件、`Repository` 端口 |
| `waves-eventing` | Kafka 事件发布（发送结果可观测）/消费自动配置 |
| `clients/` | Feign 契约与 DTO：`goods-client`、`inventory-client`、`logistics-client`、`settlement-client`，各自独立模块与版本，统一解包与 404 语义 |
| `waves-test` | 通过真实 HTTP 调用各服务的 E2E 集成测试（7 组测试，含网关路由回归） |
| `waves-frontend` | React 管理端（7 个业务域 + 任务中心，含 Storybook 调试台），独立 pnpm 项目 |

### Module Dependencies（同步调用）

```
waves-bom → waves-common → waves-eventing / clients/*-client → 各业务服务

purchase ──Feign──→ goods, inventory         （收货/退货 → 出入库单）
order    ──Feign──→ goods, inventory, logistics（履约 → 出库单；包裹交接 → 运单）
transfer ──Feign──→ inventory, logistics     （调拨出入库；履约交运 → 运单）
task     ──REST(经网关)──→ 各业务域 save/list/validate-batch（默认 waves.task.save-invoker.base-url=http://localhost:8080；预检查等按需 Feign）
```

业务服务间同步调用只依赖目标服务的 `clients/waves-*-client` 契约模块（`@FeignClient(url = "${xxx.service.url}")`），不依赖服务实现。跨域及同域跨聚合联动走 Kafka 事件（见 Event Publishing 一节）。

## Key Design Patterns

1. **统一响应、解包与异常** — 所有 API 返回 `ResponseDto<T>`（code/message/data），列表分页为 `PageResponse`；Feign 调用统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义；`GlobalExceptionHandler` 自动配置已下沉 `waves-common`
2. **分区错误码** — `BusinessException` 携带按域分段的错误码（`waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt`）：`1xxx` 商品、`2xxx` 订单/履约/包裹、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9xxx` 通用并发冲突（如 `9001 CONCURRENT_CONFLICT`，`db` profile 下 `@Version` 乐观锁冲突可安全重试）
3. **参数校验** — `@Valid` + Jakarta Validation
4. **端口-适配器** — 持久化走 `Repository<T, ID>` 端口 + Spring Profile 切换 `in-memory`/`db` 实现；事件走 `EventPublisher` 端口 + Kafka 适配，业务服务不直接依赖 `KafkaTemplate` 或具体存储
5. **服务间同步调用用 OpenFeign**（不是 RestTemplate），契约收敛在 `clients/*-client`
6. **单据驱动库存** — 库存只通过入库单/出库单变更；销售履约单创建锁定库存、交接扣减、取消释放；调拨发货记目的仓在途（`inTransitQty`），签收从在途转可用
7. **单据编码引用** — 模块间通过单据编码（`purchaseOrderCode`、`outboundOrderCode`、`transferPlanCode` 等）关联，不使用数据库 ID
8. **DDD 聚合边界与自域事件（`waves-transfer`）** — 聚合状态迁移收口在聚合根内部，同服务跨聚合联动（`TransferPlan` / `TransferOrder` / `TransferFulfillment`）统一走 Kafka 领域事件异步推进，不在同一事务双写多聚合
9. **声明式导入/导出框架（`waves-task`）** — `@SheetModel` / `@SheetField` 注解单一事实源生成动态模板与表头校验，`ImportBinding` / `ExportBinding` 通过网关 REST 解耦 save/list 接口（详见 `docs/import-export-framework-design.md`）

## Common Development Commands

### JAVA_HOME 前置要求（每次 shell 必须）

JDK 21 才能编译。若本机默认 `java` 不是 21，不设置 `JAVA_HOME` 直接跑 `./mvnw` 会失败（当前开发机示例）：

```bash
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/21.0.8-graal
```

### Build（无根 reactor，先 install 共享模块）

```bash
# 1. 先按依赖顺序安装共享模块（业务模块从本地 ~/.m2 解析兄弟模块）
for m in waves-bom waves-common waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done

# 2. 构建/安装单个业务模块（含单元测试，排除 integration 组）
./mvnw -f waves-goods/pom.xml install -DexcludedGroups=integration

# 3. 只跑某个模块的单元测试
./mvnw -f waves-transfer/pom.xml test

# 4. 改了 client 契约后，重新 install 对应 client，业务模块才能看到新版本
./mvnw -f clients/goods-client/pom.xml install -DskipTests
```

**注意**：`./mvnw clean install`、`./mvnw -pl <module> -am` 等以根 reactor 为前提的命令在本仓库**不可用**（无根 `pom.xml`），必须用 `-f <module>/pom.xml`。

**Nexus 镜像坑**：若 `~/.m2/settings.xml` 的 `mirrorOf=*` 劫持兄弟模块解析，可能出现明明 install 过却解析不到的间歇性编译失败。规避：加 `-nsu`（不快照更新）强制走本地仓库，或 `-o` 离线模式。

### Run Services（按依赖顺序）

```bash
# 每个服务一个终端；顺序：goods → inventory → logistics → purchase/order/transfer → settlement → gateway
./mvnw -f waves-goods/pom.xml      spring-boot:run   # 8081
./mvnw -f waves-inventory/pom.xml  spring-boot:run   # 8086
./mvnw -f waves-logistics/pom.xml  spring-boot:run   # 8088
./mvnw -f waves-purchase/pom.xml   spring-boot:run   # 8085
./mvnw -f waves-order/pom.xml      spring-boot:run   # 8082
./mvnw -f waves-transfer/pom.xml   spring-boot:run   # 8087
./mvnw -f waves-settlement/pom.xml spring-boot:run   # 8083
./mvnw -f waves-gateway/pom.xml    spring-boot:run   # 8080（建议启动，统一入口）
./mvnw -f waves-task/pom.xml       spring-boot:run   # 8091（按需；通用导入/导出默认经网关 :8080 访问下游）
```

本地默认 `in-memory` profile，无需数据库。调拨跨聚合联动、订单同步、结算事件、调拨签收等异步链路需要 Kafka：

```bash
docker compose -f docker-compose.kafka.yml up -d
./mvnw -f waves-order-sync/pom.xml spring-boot:run   # 8090
```

健康检查：`curl http://localhost:8081/actuator/health`（其余服务同理）。

### Docker 容器化构建与运行（全栈默认方式）

所有服务都有多阶段 Dockerfile，时区统一 `Asia/Shanghai`。

**关键文件**：
- `Dockerfile.base` — 共享构建镜像，把 7 个共享模块（`waves-bom` / `waves-common` / `waves-eventing` / `clients` 下 4 个 client）install 到 `/root/.m2`。按模块分层（每模块 COPY + RUN 独立成层）；Docker 层链会重跑被改模块及其后续模块，把变更频繁的 client 放后面可减少重建范围。
- `waves-{service}/Dockerfile` — 各服务镜像，均 `FROM waves-base:local AS build`，build context 是 repo 根（`.`）。
- `waves-frontend/Dockerfile` + `waves-frontend/nginx.conf` — pnpm build + nginx 托管，`/api/` 反代到 gateway，build context 是 `waves-frontend/` 子目录。
- `docker-compose.yml` — 全系统编排（kafka + postgres + prometheus + grafana + 10 后端 + 前端），跨服务 URL 通过 env 覆盖（如 `GOODS_SERVICE_URL=http://waves-goods:8081`）；已加固 `service_healthy` 就绪依赖、`restart: unless-stopped` 与容器内存限制（`mem_limit`）。
- `docker-compose.kafka.yml` — 仅 Kafka（混合调试模式：服务跑宿主机，连 `localhost:9092`）。
- `docker/maven-settings.xml` — 内部 nexus 镜像加速（gitignored，不入库）。
- `scripts/docker-build.sh` — 智能构建入口。

**构建镜像**：
```bash
./scripts/docker-build.sh                  # TUI 多选（fzf，Tab 多选 + 模糊搜索）
./scripts/docker-build.sh waves-goods      # 直接指定服务
./scripts/docker-build.sh --all            # 全部 11 个服务
./scripts/docker-build.sh --backend        # 10 个后端服务
./scripts/docker-build.sh --frontend       # 仅前端
./scripts/docker-build.sh --no-base waves-goods  # 跳过 base 构建（罕见，只为省 ~0.1s）
```

脚本自动先 `docker build Dockerfile.base`（Docker 分层缓存命中 <1s），再 `docker compose build <选中服务>`。改单个共享模块（如 `clients/goods-client`）时，Docker 自动重跑 base 中该模块及其后续层的 COPY+RUN，再重建受影响的服务，不需要手动判断。

**启动系统**：
```bash
docker compose up -d                              # 全容器化模式
docker compose -f docker-compose.kafka.yml up -d  # 仅 Kafka，服务跑宿主机做混合调试
```

compose 下 8 个持久化服务（`goods` / `inventory` / `purchase` / `order` / `logistics` / `settlement` / `transfer` / `task`）默认 `SPRING_PROFILES_ACTIVE=db`（PostgreSQL + Flyway，各服务独立 database），`order-sync` 默认 Mock 拉单，`gateway` 用 `docker` profile 连容器网络。入口：前端 `http://localhost`、网关 `:8080`、Grafana `:3000`、Prometheus `:9090`、PostgreSQL `:5432`、Kafka `:9092`。

**缓存性能基线**（参考）：
| 场景 | 耗时 |
|---|---|
| base 全缓存命中 | ~0.1s |
| 单后端服务冷构建（`--no-cache`） | ~28s |
| 前端冷构建 | ~38s |
| 单服务缓存命中 | ~0.25s |
| 全部 11 服务缓存命中（串行） | ~1-3 min |

**注意事项**：
- 不要用 `docker compose build --parallel`，全缓存命中时反而更慢（Docker daemon 锁竞争）
- `waves-base:local` 只是本地构建缓存，不要 push 到 registry
- 首次构建前确保 `docker/maven-settings.xml` 存在（从宿主 `~/.m2/settings.xml` 复制，或空 `<settings/>`）
- 业务服务间互相调用走容器网络（`http://waves-{service}:{port}`），宿主访问走 `localhost:{port}` 或经 gateway `http://localhost:8080/api/...`
- **重建后端容器后无需重启前端** — `nginx.conf` 已配置 `resolver 127.0.0.11 valid=5s` + `set $upstream` 动态解析，gateway 容器换 IP 后最多 5s 自动恢复。Spring Cloud Gateway 仍会缓存后端 IP，如果重建了被 gateway 直连的后端服务（goods/order 等），需 `docker compose restart waves-gateway` 刷新
- **compose 是 db profile，数据在卷里持久化** — 清空数据用 `docker compose down -v`；本地 Maven `in-memory` 模式才是重启即清空，重复跑固定编码的脚本（`scripts/happy-path.sh` 等）前先重启相关服务
- **所有服务暴露 `/actuator/health`** — `curl http://localhost:{port}/actuator/health` → `{"status":"UP"}`

### Frontend（`waves-frontend/`）

前置要求：Node.js 22 + pnpm 11（与 CI 和 `waves-frontend/pnpm-workspace.yaml` 一致）。

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev            # 监听 127.0.0.1:5173，/api 代理到网关 :8080
pnpm typecheck      # tsc -b --noEmit
pnpm lint           # biome check .
pnpm test           # vitest run
pnpm build          # vite build
pnpm build:check    # vite build && tsc -b --noEmit
pnpm storybook      # Storybook 8 调试台（:6006）
```

## API Gateway

网关按 `/api/*` 业务前缀路由，**路由细节以 `waves-gateway/src/main/resources/application.yml` 为准**（核对时共 **33 条**路由；容器环境见 `waves-gateway/src/main/resources/application-docker.yml`）。

关键语义：
- 每条路由 `Path=/api/{resource}/**` predicate + `RewritePath` **保留** `/api/{resource}` 前缀转发（不是移除前缀——后端 Controller 本身就挂在 `/api/...` 路径上）
- 路由按资源划分而非按服务划分：如 `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group` 都指向 `waves-goods`（8081）
- `docker` profile 把路由 URI 从 `localhost` 切到容器网络

前缀 → 服务概览：

| 服务 | 路由前缀 |
|------|----------|
| `waves-goods`（8081） | `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group` |
| `waves-order`（8082） | `/api/sales-order`、`/api/fulfillment-order`、`/api/package` |
| `waves-settlement`（8083） | `/api/settlement-order`、`/api/settlement-item`、`/api/payment` |
| `waves-purchase`（8085） | `/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis` |
| `waves-inventory`（8086） | `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order` |
| `waves-transfer`（8087） | `/api/transfer-plan`、`/api/transfer-order`、`/api/transfer-fulfillment`、`/api/box` |
| `waves-logistics`（8088） | `/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment` |
| `waves-order-sync`（8090） | `/api/sync` |
| `waves-task`（8091） | `/api/task` |
| `waves-base`（8084） | `/api/base`（占位，无运行实例） |

```bash
curl http://localhost:8080/actuator/gateway/routes   # 查看已加载路由
```

## Testing

### 测试现状（如实）

- **已有单元/契约测试的模块**：`waves-common`、`waves-eventing`、`clients/*-client`（4 个契约测试）、`waves-goods`、`waves-inventory`、`waves-purchase`、`waves-order`（含并发测试）、`waves-settlement`、`waves-transfer`、`waves-task`、`waves-order-sync`
- **暂无单元测试**：`waves-logistics`、`waves-gateway`（`goods`/`purchase`/`inventory` 覆盖仍偏薄，补齐计划见 `docs/roadmap.md` 阶段 2）
- **E2E 集成测试**：`waves-test` 通过真实 HTTP 调用运行中的服务（**7 个 `@Tag("integration")` 测试类**，覆盖库存/采购/订单/物流/结算/调拨链路 + 经网关路由回归 `GatewayRoutingE2ETest`），默认被 `excludedGroups=integration` 排除
- **前端测试**：`waves-frontend` 已接入 Vitest + Testing Library（工具/契约/schema/xlsx 测试）与 Biome lint；组件与交互测试待补齐

```bash
# 后端单元测试（CI 同款命令，排除 integration 组）
./mvnw -f waves-transfer/pom.xml test
./mvnw -f waves-task/pom.xml install -DexcludedGroups=integration

# 前端检查与单元测试
cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test

# E2E 集成测试：先按启动顺序起 goods/inventory/purchase/order/logistics/settlement/transfer/gateway + Kafka
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration
# 服务地址可覆盖：-Dgoods.url=... -Dinventory.url=...（见 waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt）
```

### 端到端脚本

```bash
./scripts/happy-path.sh     # 采购 → 入库 → 销售订单 → 履约 → 出库（经网关；固定编码 PO-001 等，重跑前重启相关 in-memory 服务）
./test-product-center.sh    # 商品中心 API（直连 8081）
./transfer-test.sh          # 调拨链路，会自行启动 Kafka 和所需服务
```

手动 API 示例与故障排查见 `QUICKSTART.md`（含最小商品中心链路的 curl 序列）。

## Business Flow（六条主链路）

```
采购入库：采购单(建/提交/确认/发货) → 收货单 → 确认收货 → 自动创建并确认入库单 → 可用库存 +N → 发布采购入库结算请求
销售履约：销售订单(建/确认) → 履约单(按仓库拆单，出库单锁定库存) → 拣货 → 包裹(打包/交接) → 出库单确认 locked 扣减 → 物流创建运单 → 订单 SHIPPED 时发布应收请求
调拨：    调拨计划(建/导入额度批次/提交) → 调拨单(确认占额 + 出库锁库) → 调拨履约单(合单装箱/派发/交运扣减源仓 + 记目的仓在途) → 多包裹发货(ShipmentCompleted) → 签收(在途转可用 + 域内事件回写调拨单)
结算：    采购入库/采购退货/销售应收/运费应付 → Kafka 结算请求事件 → 结算服务幂等生成明细 → 归集结算单 → 确认 → 对账 → 收付款 → 关闭
订单同步：外部平台(Mock/Amazon 占位) → waves-order-sync 拉单 → PlatformOrderReceived 事件 → 订单服务幂等创建销售订单
导入导出：@SheetModel 动态模板下载 / 前端在线表格预检查 → waves-task 异步行级执行(经网关 REST 调 save/list) → 实时进度/失败行重导/结果 workbook 下载
```

各域详细设计见 `docs/{product-center,inventory,purchase,order,logistics,settlement,transfer-feature,task-module,order-sync}-design.md`、`docs/transfer-ddd/` 及 `docs/import-export-framework-design.md`。

## Event Publishing（Kafka 领域事件）

`waves-common` 定义 `DomainEvent<A, P>` 抽象基类与 `EventPublisher` 端口；`waves-eventing` 提供 Kafka 适配（自动配置，topic 名 = 事件类 `simpleName`，消息 key = `aggregateId`）。**17 类事件已定义（7 类跨服务：6 投产 + 1 预留；10 类调拨域内跨聚合），全仓共 16 个 `@KafkaListener`**：

### 跨服务领域事件（7 类）

| 事件 | 生产 → 消费 | 用途 |
|------|-------------|------|
| `PlatformOrderReceived` | order-sync → order | 平台订单进入订单服务并幂等建单 |
| `ShipmentCompleted` | logistics → inventory / transfer | 多包裹发货完成 → 目标仓入库单确认 / 履约箱签收 |
| `SalesOrderReceivableRequested` | order → settlement | 销售订单应收 |
| `PurchaseInboundSettlementRequested` | purchase → settlement | 采购入库应付 |
| `PurchaseReturnSettlementRequested` | purchase → settlement | 采购退货冲减应付/应收 |
| `ShipmentFreightSettlementRequested` | logistics → settlement | 运费应付 |
| `TransferCompleted` | transfer 生产 | 暂无消费方（预留，规划中 `waves-stats` 消费） |

### 调拨域内聚合协作事件（10 类）

`TransferOrderConfirmed`、`TransferOrderCancelled`、`TransferPlanCancelled`，以及 7 类 `TransferFulfillment*`（`Created`、`MemberAdded`、`Dispatched`、`Packed`、`Transported`、`Delivered`、`Cancelled`）。除 `TransferPlanCancelled` 外，其余 9 类均由 `waves-transfer` 的 `TransferDomainEventConsumer`（9 个 `@KafkaListener`）消费，异步推进跨聚合状态。

### 事件位置、新增与可靠性

- 事件类在 `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/`；消费方为各服务的 `consumer/` 包（16 个 `@KafkaListener`：`transfer` 10 个、`settlement` 4 个、`order` 1 个、`inventory` 1 个）。事件设计详见 `docs/kafka-domain-event-design.md` 与 `docs/transfer-ddd/transfer-domain-design.md`。
- 新增事件：业务服务已普遍依赖 `waves-eventing` 并注入 `EventPublisher`（不要直接注入 `KafkaTemplate`），新增事件只需在 `waves-common/event/` 定义事件类并在业务服务里 `publish`。
- **可靠性现状**：发布端监听异步 send Future 使发送失败可观测；消费端 3 次重试 + DLT 死信兜底已生效（`settlement` DLT 序列化已修）。Transactional Outbox 与全仓 DLT 监控/重放列入 `docs/roadmap.md` 阶段 1。

## Repository Pattern（持久化端口）

持久化采用端口-适配器模式，`Repository<T, ID>` 端口在 `waves-common/repository/`，实现按 Spring Profile 切换：

- **`in-memory`（本地默认）**：各模块 `repository/InMemory{Entity}Repository`（`@Profile("in-memory")`），`ConcurrentHashMap` + `AtomicLong`；服务层不直接持有 Map/idGenerator
- **`db`（已全面落地）**：各模块 `repository/jpa/` 下 JPA 实现 + `application-db.properties`，PostgreSQL 16 + Flyway；`ddl-auto=validate`，schema 只由 `db/migration/<service>/V*.sql`（8 个服务目录）管理，建库脚本在 `db/init/`；每服务独立 database；已落实行锁与 `@Version` 乐观锁（冲突返 `9001`）、单据原子化与 `updatedAt` 双 profile 一致

实现细节与迁移脚本规范见 `docs/postgresql-jpa-flyway-design.md`（权威出处）；端口抽象的原始设计见 `docs/persistence-design.md`。

特殊约定：`InventoryRepository` 按语义键 `(warehouseCode, skuCode)` 存取，不继承 `Repository<T, Long>`；库存流水是 append-only ledger；`InventoryService` 的 `synchronized` 事务语义保留在服务层（db 模式由 JPA 锁机制承接，服务代码不变）。聚合子实体（如 `ShipmentEvent`、`BoxItem`、`QuotaFlow`、`QuantityFlow`）随聚合根一起持久化，无独立 Repository。

## Configuration Files

- **无根 POM**；各模块独立 `pom.xml`，`sourceDirectory` 为 `src/main/kotlin`；`clients/pom.xml` 聚合 4 个 client
- 各服务 `src/main/resources/application.properties`：端口、`spring.profiles.active=in-memory`、下游服务地址（`goods.service.url`、`inventory.service.url`、`logistics.service.url`、`waves.task.save-invoker.base-url` 等，均可被 env/`-D` 覆盖）
- `application-db.properties`、`application-docker.yml`（网关）、`application-in-memory.properties`（`waves-goods`、`waves-task`）：各环境配置变体
- `waves-gateway/src/main/resources/application.yml`：全部路由（本文件是路由权威出处，共 33 条）
- CI：`.github/workflows/ci.yml` + `.github/scripts/affected-modules.py`（模块清单单一事实源 + 自身单测）——后端按序 `-f` install 共享模块，再差异构建测试受影响模块（`-DexcludedGroups=integration`）；前端执行 typecheck / lint / test / build（Node 22 + pnpm 11）

## Service Startup Order

`goods`（8081）→ `inventory`（8086）→ `logistics`（8088）→ `purchase`（8085）/ `order`（8082）/ `transfer`（8087）→ `settlement`（8083）→ `gateway`（8080）。违反顺序会导致 Feign 调用失败。`task`（8091，通用调用走网关）、`order-sync`（8090，需 Kafka）按需启动。

## File Structure Reference

```
waves-projects/（根目录无 pom.xml）
├── AGENTS.md                     # 跨 Agent 统一仓库指令（权威出处）
├── CLAUDE.md                     # 通过 @AGENTS.md 引用统一指令
├── waves-bom/                    # 依赖版本 BOM
├── waves-common/                 # BaseEntity/AggregateRoot/枚举/DTO/错误码/GlobalExceptionHandler/事件/Repository 端口
│   └── src/main/kotlin/cc/miaooo/waves/common/{entity,enum,dto,event,exception,repository}
├── waves-eventing/               # KafkaEventPublisher + 自动配置
├── clients/                      # Feign 契约聚合（pom.xml + 4 个 client 子模块，均含契约测试）
│   └── goods-client|inventory-client|logistics-client|settlement-client/
├── waves-goods/ waves-inventory/ waves-purchase/ waves-order/
├── waves-logistics/ waves-settlement/ waves-transfer/
├── waves-task/ waves-order-sync/ waves-gateway/ waves-base/
│   └── 每服务：src/main/kotlin/.../{controller,service,repository,consumer?} + resources
├── waves-test/                   # E2E 集成测试（HTTP 调真实服务，7 组 @Tag("integration")）
├── waves-frontend/               # React 管理端（独立 pnpm 工程，7 业务域 + 任务中心 + Storybook 8）
├── db/init/ db/migration/<service>/   # PostgreSQL 建库 + Flyway 迁移（8 个服务）
├── docs/                         # 各域设计文档 + roadmap.md
├── scripts/                      # docker-build.sh、happy-path.sh
├── docker-compose.yml / docker-compose.kafka.yml / Dockerfile.base
├── test-product-center.sh / transfer-test.sh   # 根目录的链路脚本
├── README.md / QUICKSTART.md / PROJECT_SUMMARY.md
└── mvnw / mvnw.cmd
```

前端说明：`waves-frontend/` 是独立 pnpm 项目，开发服务器 `:5173`（dev proxy 转发 `/api/*` → gateway `:8080`），构建产物由 Nginx 托管并反代 `/api/`；前后端契约以 Zod schema 对齐后端 DTO。**技术栈与依赖清单以 `waves-frontend/package.json` 为准**，架构设计见 `docs/frontend-architecture-design.md`。

## Important Notes

### 当前状态（如实）
- 默认 `in-memory` 便于开发调试；`db` profile（PostgreSQL + JPA + Flyway）已全面落地，compose 默认即 `db`
- 全仓 21 项审计缺陷（#10–#30）、调拨 DDD 三聚合（#41–#46 / #52）、声明式导入/导出框架 Phase A 与任务中心（#47 / #49–#51）均已落地
- 网关无鉴权，前端无登录页——鉴权 / 可观测 / Outbox 与 DLT 闭环 / 对象存储是下一步重点（`docs/roadmap.md` 阶段 1）
- `waves-logistics`、`waves-gateway` 仍缺单元测试，`goods`/`purchase`/`inventory` 覆盖仍偏薄；JaCoCo 仅接 4 个模块无门禁；`waves-frontend/Dockerfile` 仍为 Node 20 + pnpm 9.15（待对齐 CI 的 Node 22 + pnpm 11）
- 跨服务一致性依赖事件最终一致，无分布式事务；无服务发现/配置中心

### Roadmap 与设计文档
现状、优先级与「暂缓事项」以 `docs/roadmap.md` 为准（原则：先稳定，再生产化，按需演进平台体验，最后大规模业务增量）。全部设计文档索引见 `README.md`「设计文档」一节与 `docs/roadmap.md` 第十节。

## Future Extensions（对照 `docs/roadmap.md`）

- ✅ API Gateway（Spring Cloud Gateway，YAML 33 条路由）
- ✅ Database integration（PostgreSQL 16 + JPA + Flyway，db profile 已落地）
- ✅ Message queue（Kafka 领域事件：7 跨服务 + 10 调拨域内）
- ✅ Monitoring（Prometheus + Grafana，compose 内置）
- ✅ 全仓 21 项审计清零（P0 业务/P1 Kafka 与 Task/P2 异常与解包/并发锁/CI 单一事实源/契约测试/前端卫生）
- ✅ 调拨域 DDD 三聚合与前端 B2 一期；声明式导入/导出框架 Phase A 与任务中心
- ⏳ 阶段 0 收尾：`db` 冒烟、E2E 进 CI、脚本回归、前端 Dockerfile 对齐、运行手册、关闭 #31
- ⏳ 阶段 1 生产化：鉴权（网关 JWT/OIDC、REST/Feign 透传、前端登录）、可观测（OpenTelemetry、结构化日志、告警）、Transactional Outbox + DLT 重放监控、对象存储
- ⏳ 阶段 2 质量巩固：补齐 `waves-logistics` / `waves-gateway` 及核心服务单测、JaCoCo 门禁、前端组件与交互测试
- ⏳ 阶段 3 增量与延展：导入/导出映射外部化（#48）、B2 设计体系推广、`waves-stats` 看板（8089 预留）、真实平台同步、结算增强
- ⏸️ 暂缓：大型新业务域（stats/真实平台）待阶段 0–1 完成；Nacos（按部署形态再定）；分布式事务（Seata，暂缓）
