# Waves 电商后台 - 项目总结

## 📋 项目概述

Waves 是一个基于 **Spring Boot + Kotlin** 的电商后台系统：后端按业务域拆分为 **10 个可运行服务**，前端是独立的 **React 管理端**。服务间同步调用使用 OpenFeign（`waves-*-client` 契约模块），跨域联动通过 Kafka 领域事件解耦。

仓库没有根聚合 POM；每个服务用自己的 POM 独立构建，client 由 `clients/pom.xml` 聚合构建。默认以 `in-memory` 配置运行，无需数据库即可启动；也可以切换 `db` profile 使用 PostgreSQL 16（Spring Data JPA + Flyway）。

## 🏗️ 项目架构

### 可运行服务

| 服务 | 端口 | 业务域 | 主要能力 |
|------|------|--------|----------|
| `waves-gateway` | 8080 | 网关 | Spring Cloud Gateway 统一入口，按 `/api/*` 前缀路由 |
| `waves-goods` | 8081 | 商品 | 分类、属性定义/属性组、SPU、单品/组合 SKU、平台商品 Goods |
| `waves-order` | 8082 | 订单 | 销售订单、履约单、包裹，及取消时的库存级联 |
| `waves-settlement` | 8083 | 结算 | 结算单、结算明细、收付款，消费结算请求事件 |
| `waves-purchase` | 8085 | 采购 | 供应商、采购单、收货单、采购退货、成本分析 |
| `waves-inventory` | 8086 | 库存 | 仓库、可用/锁定/在途/不可用库存、出入库单、库存流水 |
| `waves-transfer` | 8087 | 调拨 | 仓库间调拨单、箱、发货与签收 |
| `waves-logistics` | 8088 | 物流 | 物流渠道、运费模板/计算、运单与轨迹、多包裹发货 |
| `waves-order-sync` | 8090 | 订单同步 | 外部平台拉单（可插拔同步器）+ Mock |
| `waves-task` | 8091 | 任务 | 异步任务、xlsx 导入/导出、后台任务与结果下载 |

### 支撑模块

| 模块 | 类型 | 说明 |
|------|------|------|
| `waves-bom` | BOM | 统一依赖版本（Spring Boot / Cloud / Kotlin 等） |
| `waves-common` | 共享库 | 实体基类、枚举、DTO、错误码、领域事件、Repository 端口 |
| `waves-eventing` | 共享库 | Kafka 事件发布/消费自动配置 |
| `clients/` | 共享库 | Feign 契约与 DTO（`waves-*-client`，goods / inventory / logistics / settlement），每个 client 独立模块与版本 |
| `waves-base` | 共享库 | 基础模块，没有启动类（8084 仅作网关路由占位） |
| `waves-test` | 测试模块 | 通过真实 HTTP 调用各服务的 E2E 测试 |
| `waves-frontend` | 前端工程 | React 管理端，独立 pnpm 项目（非 Maven 模块） |

### 依赖原则

- **同步调用**：调用方只依赖目标服务的 `waves-*-client` 模块，通过 Feign 调用，不依赖服务实现。
- **异步事件**：`waves-common` 定义 `DomainEvent` / `EventPublisher`，`waves-eventing` 提供 Kafka 适配；topic 名为事件类名。
- **统一入口**：前端只访问网关；开发态由 Vite 代理 `/api`，生产态由 Nginx 反代。

### 技术栈

| 技术 | 版本 | 用途 |
|------|------|------|
| Java | 21 | 运行环境 |
| Kotlin | 2.1.20 | 后端开发语言 |
| Spring Boot | 3.4.2 | 应用框架 |
| Spring Cloud | 2024.0.0 | Gateway / OpenFeign |
| Maven | 3.6+（或 `./mvnw`，wrapper 3.9.12） | 构建工具 |
| PostgreSQL | 16 | `db` profile 的持久化存储 |
| Kafka | KRaft 单节点（compose 提供） | 领域事件总线 |
| React | 19 + TypeScript + Vite | 前端框架与构建 |
| TanStack / Zustand / RHF / Zod | — | 路由、查询、表格、状态与表单校验 |
| Tailwind v4 / shadcn/ui / Biome | — | 样式、组件与代码检查 |
| Actuator + Micrometer / Prometheus / Grafana | — | 健康检查与监控 |

## 📦 模块说明

### 1. waves-goods（商品中心，8081）

负责商品基础数据与平台刊登：

- 分类、属性定义、属性组（属性组中定义 required）。
- SPU、单品 SKU、组合 SKU（组合品不能嵌套组合品）。
- 平台商品 Goods：关联产品 SKU 后才能上架；状态包括 `DRAFT`、`ON_SALE`、`OFF_SALE`、`SUSPENDED`。
- 双属性体系：商品属性与平台属性（ASIN/FNSKU 等）。

### 2. waves-inventory（库存中心，8086）

- 仓库管理（自有仓/第三方仓/海外仓/退货仓）。
- 库存四量：可用、锁定、在途、不可用。
- 入库单（`PROCESSING` → `CONFIRMED`）、出库单（`PROCESSING` → `CONFIRMED` / `CANCELLED`）。
- 不可变库存流水，记录变更前后余额。
- 销售/调拨出库单创建即锁定，确认扣减，取消释放；支持质检冻结/解冻与库存调整。
- 消费 `ShipmentCompleted`，确认多包裹发货对应的调拨入库单（`IB-MPS-*`）。

### 3. waves-purchase（采购，8085）

- 供应商管理。
- 采购单：`DRAFT` → `SUBMITTED` → `CONFIRMED` → `SHIPPED` → `PARTIAL_RECEIVED` / `FULLY_RECEIVED` → `CLOSED`，可取消。
- 收货单：支持多采购单、指定仓库，确认时自动创建并确认入库单。
- 采购退货、按供应商/按 SKU/总览的成本分析。
- 入库/退货确认后发布结算请求事件。

### 4. waves-order（订单，8082）

- 销售订单：`PENDING` → `CONFIRMED` → `FULFILLING` → `SHIPPED`；支持取消（`CANCELLED`）。
- 履约单：按仓库拆分；创建时在库存服务创建出库单并锁定库存。
- 包裹：履约单 1:N 包裹，支持打包、称重、交接。
- 跨模块联动：取消履约单释放库存，包裹交接确认出库并创建运单；全部履约单发货、订单进入 `SHIPPED` 时发布应收事件。

### 5. waves-logistics（物流，8088）

- 物流渠道管理。
- 运费模板与运费计算（按国家/区域/重量等）。
- 运单创建、面单打印、揽收、轨迹事件、完成与异常。
- 多包裹货件：按箱交运，全部箱签收后发布 `ShipmentCompleted`；运单完成发布运费结算请求。

### 6. waves-settlement（结算，8083）

- 结算单：`DRAFT` → `CONFIRMED` → `RECONCILED` → `PARTIALLY_PAID` ⇄ `PAID` → `CLOSED`；`DRAFT`/`CONFIRMED` 可作废。
- 结算明细按来源归集，收付款登记后自动累计已收/已付金额。
- 消费采购入库应付、采购退货负应付、销售应收、运费应付四类事件，幂等生成明细。

### 7. waves-transfer（调拨，8087）

- 仓库间调拨单：`DRAFT` → `CONFIRMED` → `DISPATCHING` → `IN_TRANSIT` → `COMPLETED`，可取消。
- 调拨箱、分批交运与目标仓签收。
- 出货通过库存出库单锁定/扣减，签收通过入库单增加目标仓可用库存；物流环节复用多包裹发货。
- 签收由 `ShipmentCompleted` 事件驱动。

### 8. waves-task（任务，8091）

- 异步任务与后台任务。
- xlsx 导入/导出，任务结果下载、取消、删除。
- 本机文件存储（`waves.task.storage.profile=local`），多实例部署时需要共享存储。

### 9. waves-order-sync（订单同步，8090）

- `OrderSynchronizer` 端口按平台扩展，调度器自动收集所有实现。
- 内置 Mock 同步器（`waves.sync.mock.enabled` 默认关闭）和 Amazon 占位实现；接入真实平台时替换 `pull()`。
- 拉到的订单通过 `PlatformOrderReceived` 事件投递到订单服务，由订单服务幂等创建销售订单。

### 10. waves-gateway（网关，8080）

- Spring Cloud Gateway（WebFlux）统一入口。
- 路由按业务前缀划分，`docker` profile 将 URI 从 `localhost` 切换到容器网络。
- 提供 `/actuator/gateway/routes` 查看已加载路由。

## 🔄 核心业务流程

### 采购入库

```
采购单（建单/提交/确认/发货）
  → 收货单
  → 确认收货
  → 自动创建并确认入库单
  → 库存可用量增加
  → 发布采购入库结算请求
```

### 销售履约

```
销售订单（建单/确认）
  → 履约单创建（按仓库拆单，出库单锁定库存）
  → 拣货
  → 包裹（打包/交接）
  → 出库单确认，locked 扣减
  → 物流创建运单
  → 销售订单进入 SHIPPED（全部履约单已发货）
```

取消履约单会释放对应库存；订单进入 `SHIPPED` 时发布应收请求。

### 结算

```
采购入库 / 采购退货 / 销售应收 / 运费应付
  → Kafka 结算请求事件
  → 结算服务幂等生成结算明细
  → 归集为结算单
  → 确认 → 对账 → 收付款 → 关闭
```

### 调拨

```
调拨单（建单/确认）
  → 创建调拨箱
  → 分批交运（出库单锁定/扣减源仓库存）
  → 物流多包裹发货
  → ShipmentCompleted 事件
  → 目标仓签收（入库单确认）
  → 调拨完成
```

### 平台订单同步

```
外部平台（Mock / Amazon 占位 / 自定义实现）
  → waves-order-sync 拉单
  → PlatformOrderReceived 事件
  → 订单服务幂等创建销售订单
```

## 🔔 领域事件

| 事件 | 生产 → 消费 | 用途 |
|------|-------------|------|
| `PlatformOrderReceived` | order-sync → order | 平台订单进入订单服务 |
| `ShipmentCompleted` | logistics → inventory / transfer | 多包裹货件全部签收 → 调拨入库单确认 / 箱签收 |
| `SalesOrderReceivableRequested` | order → settlement | 销售订单应收 |
| `PurchaseInboundSettlementRequested` | purchase → settlement | 采购入库应付 |
| `PurchaseReturnSettlementRequested` | purchase → settlement | 采购退货冲减应付（负应付） |
| `ShipmentFreightSettlementRequested` | logistics → settlement | 运费应付 |

事件类定义在 `waves-common` 的 `event/` 包，事件发布通过 `EventPublisher` 端口完成，业务服务不直接依赖 `KafkaTemplate`。

## 💾 数据与配置

### 运行配置

| 配置 | 说明 |
|------|------|
| `in-memory`（默认） | 各业务服务 `application.properties` 设置 `spring.profiles.active=in-memory`，数据存在 JVM 堆内，重启即清空 |
| `db` | 8 个持久化服务（goods/inventory/purchase/order/logistics/settlement/transfer/task）提供 `application-db.properties`，使用 PostgreSQL + JPA + Flyway |
| `docker` | 仅网关使用，把路由 URI 切换到容器网络 |

`db` 模式下每个持久化服务使用独立 database（`waves_goods`、`waves_inventory` 等）：

- 初始化脚本在 `db/init/`，负责建库和建用户。
- 迁移脚本在 `db/migration/<service>/V*.sql`，由各服务独立执行。
- `spring.jpa.hibernate.ddl-auto=validate`，schema 只由 Flyway 管理。

`waves-order-sync` 目前只有 `in-memory` 配置。服务地址（如 `goods.service.url`、`inventory.service.url`）、端口和 Kafka 地址都可以通过环境变量或 `-D` 参数覆盖。

## ✅ 测试与验证

### 单元测试

`waves-common`、`waves-eventing`、`clients/*-client`、`waves-goods`、`waves-inventory`、`waves-purchase`、`waves-order`、`waves-settlement`、`waves-transfer`、`waves-task`、`waves-order-sync` 与 `waves-test`（底座单测）均已配置 Kotlin/JUnit 单元或契约测试，`waves-logistics` 与 `waves-gateway` 待补充（见 [`docs/roadmap.md`](docs/roadmap.md) 阶段 2）。有单测的模块例如：

```bash
./mvnw -f waves-transfer/pom.xml test
./mvnw -f waves-task/pom.xml test
./mvnw -f waves-test/pom.xml test
```

### 集成测试与 `db` 冒烟

`waves-test` 已统一收敛原 `.sh` 测试脚本的端到端验证能力，通过真实 HTTP 调用各服务（9 组 `@Tag("integration")` 套件，含 2 组 `@Tag("smoke")` 网关冒烟与 3 组 `@Tag("db-smoke")` 持久化/Flyway/DLT 冒烟）。默认被 `excludedGroups` 排除，需先启动 compose（推荐叠加 `deploy/docker-compose.e2e.yml` 关闭 Mock 定时拉单）或按序启动服务与 Kafka：

```bash
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration -Duse.gateway=true
```

服务地址与数据库连接可用 `-Dgoods.url=...`、`-Dpg.port=...`、`-Dkafka.bootstrap.servers=...` 等系统属性覆盖（详见 [`docs/runbook.md`](docs/runbook.md)）。`waves-test` 使用唯一后缀生成单据编码，支持在 `db` profile 下连续重复运行。

## 🚀 构建与部署

### Docker Compose

```bash
# 首次构建前准备 deploy/docker/maven-settings.xml（被 gitignore）
./scripts/docker-build.sh --all
docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml ps
```

compose 会启动 Kafka、PostgreSQL、8 个持久化业务服务、order-sync、网关、前端、Prometheus 和 Grafana。前端由 Nginx 托管并把 `/api/` 反代到网关。

### 本地 Maven

```bash
# 先安装共享模块
./mvnw -f waves-bom/pom.xml install
./mvnw -f waves-common/pom.xml install
./mvnw -f waves-eventing/pom.xml install
./mvnw -f clients/pom.xml install

# 再按依赖顺序启动业务服务
./mvnw -f waves-goods/pom.xml spring-boot:run
```

### 监控

所有业务服务暴露 Actuator 端点（含 `health`、`prometheus`、`metrics`）：

```bash
curl http://localhost:8081/actuator/health
```

compose 入口：

| 地址 | 说明 |
|------|------|
| <http://localhost:3000> | Grafana（admin / admin） |
| <http://localhost:9090> | Prometheus |

## 🎯 项目特点

### 优点

1. **按业务域拆分**：商品、库存、采购、订单、物流、结算、调拨、任务、订单同步职责清晰。
2. **契约模块隔离**：调用方依赖 `waves-*-client`，不直接依赖服务实现。
3. **事件解耦**：结算、库存联动、调拨签收等跨域流程通过 Kafka 领域事件完成。
4. **持久化可切换**：默认 in-memory 便于开发测试，`db` profile 提供 PostgreSQL + JPA + Flyway 的落地方案。
5. **统一响应与错误码**：所有接口返回 `ResponseDto<T>`（分页为 `PageResponse`），错误码按域分段：1xxx 商品、2xxx 订单、3xxx 结算、4xxx 采购、5xxx 库存/调拨、6xxx 物流。
6. **可验证**：`waves-test` 提供单元底座、`smoke` / `db-smoke` 与 9 组 E2E 集成测试及健康检查；`waves-logistics` 与 `waves-gateway` 单测待补齐（见 [`docs/roadmap.md`](docs/roadmap.md) 阶段 2）。
7. **前后端分离**：前端独立构建，只通过网关访问后端。

### 当前限制

1. **默认不持久化**：in-memory 数据重启即丢，生产使用需切换到 `db` 并准备 PostgreSQL。
2. **无服务发现/配置中心**：服务地址依赖配置文件或环境变量，扩缩容和地址变更需要同步配置。
3. **同步调用链**：Feign 调用是同步的，下游故障可能沿调用链放大；跨服务一致性依赖事件最终一致，没有分布式事务。
4. **订单同步覆盖有限**：目前只有 Mock 同步器和 Amazon 占位实现，接入真实平台需要实现 `OrderSynchronizer`。
5. **任务文件本地存储**：多实例部署时需要替换为共享存储。
6. **无统一认证/授权**：接口目前没有接入认证体系。
7. **运维能力有限**：有 Prometheus/Grafana 指标，但未集成日志聚合、链路追踪和告警。

## 📁 文件结构

```
waves-projects/
├── waves-bom/                     # 依赖版本 BOM
├── waves-common/                  # 共享实体、枚举、DTO、错误码、事件、Repository 端口
├── waves-eventing/                # Kafka 事件发布/消费自动配置
├── clients/                       # Feign 契约聚合目录（每个 client 独立模块/版本）
│   ├── goods-client/              # 商品 Feign 契约
│   ├── inventory-client/          # 库存 Feign 契约
│   ├── logistics-client/          # 物流 Feign 契约
│   └── settlement-client/         # 结算 Feign 契约（暂无消费方）
├── waves-goods/                   # 商品服务（8081）
├── waves-inventory/               # 库存服务（8086）
├── waves-purchase/                # 采购服务（8085）
├── waves-order/                   # 订单服务（8082）
├── waves-logistics/               # 物流服务（8088）
├── waves-settlement/              # 结算服务（8083）
├── waves-transfer/                # 调拨服务（8087）
├── waves-task/                    # 任务服务（8091）
├── waves-order-sync/              # 订单同步服务（8090）
├── waves-gateway/                 # API 网关（8080）
├── waves-base/                    # 基础共享库（无启动类）
├── waves-test/                    # HTTP 集成测试
├── waves-frontend/                # React 管理端（独立 pnpm 工程）
├── db/                            # PostgreSQL 初始化与 Flyway 迁移
├── docs/                          # 架构与模块设计文档
├── scripts/                       # Docker 构建脚本（docker-build.sh）
├── deploy/                        # 容器编排与可观测性运维配置
│   ├── docker-compose.yml         # 全系统编排
│   ├── docker-compose.e2e.yml     # E2E / db-smoke 环境覆盖
│   ├── docker-compose.kafka.yml   # 仅 Kafka（混合调试）
│   ├── docker/Dockerfile.base     # 共享构建镜像
│   └── observability/             # Prometheus / Grafana / Loki / Tempo / Alloy
└── mvnw / mvnw.cmd                # Maven Wrapper
```

仓库根目录没有 `pom.xml`，上面每个 Maven 模块都有自己的 POM；`clients/` 下有一个只做聚合的 `pom.xml`。

## 📚 设计文档

| 主题 | 文档 |
|------|------|
| 路线图 | [`docs/roadmap.md`](docs/roadmap.md) |
| 运维与排障 | [`docs/runbook.md`](docs/runbook.md) |
| 商品中心 | [`docs/product-center-design.md`](docs/product-center-design.md) |
| 库存 | [`docs/inventory-module-design.md`](docs/inventory-module-design.md) |
| 采购 | [`docs/purchase-module-design.md`](docs/purchase-module-design.md) |
| 订单 | [`docs/order-module-design.md`](docs/order-module-design.md) |
| 物流 | [`docs/logistics-module-design.md`](docs/logistics-module-design.md) |
| 结算 | [`docs/settlement-module-design.md`](docs/settlement-module-design.md) |
| 调拨 | [`docs/transfer-feature-design.md`](docs/transfer-feature-design.md)、[`docs/transfer-feature/`](docs/transfer-feature/) |
| 任务 | [`docs/task-module-design.md`](docs/task-module-design.md) |
| 订单同步 | [`docs/order-sync-design.md`](docs/order-sync-design.md) |
| 持久化 | [`docs/persistence-design.md`](docs/persistence-design.md)、[`docs/postgresql-jpa-flyway-design.md`](docs/postgresql-jpa-flyway-design.md) |
| Kafka 事件 | [`docs/kafka-domain-event-design.md`](docs/kafka-domain-event-design.md) |
| 分页 | [`docs/pagination-design.md`](docs/pagination-design.md) |
| 监控 | [`docs/Prometheus-Grafana.md`](docs/Prometheus-Grafana.md) |
| 前端 | [`docs/frontend-architecture-design.md`](docs/frontend-architecture-design.md) |

## 📞 联系方式

- 项目地址：<https://github.com/3mol/waves-projects>
- 问题反馈：<https://github.com/3mol/waves-projects/issues>

---

**项目版本**：0.0.1-SNAPSHOT

**项目状态**：开发中
