# Waves 电商后台 - 项目总结

## 📋 项目概述

Waves 是一个基于 **Spring Boot + Kotlin + Gradle 9.6.1** 的模块化电商后台系统：仓库由根 `settings.gradle.kts` 统一聚合 **29 个 Gradle 子项目**（Maven 已全面退役），运行态收敛为 **8 个常驻后端部署单元（5 个 GraalVM Native/JVM 双轨 + 3 个 JVM JAR）+ 1 个按需演示服务（`waves-demo`）**，前端是独立的 **React 管理端**。

服务间同步调用通过 OpenFeign（`clients/*-client` 契约模块）解耦，跨域及调拨域内跨聚合联动通过 Kafka 领域事件与 Transactional Outbox 解耦。默认以 `in-memory` 配置运行，切换 `db` profile 可使用 PostgreSQL 16（7 个独立 database，Spring Data JPA + 多流 Flyway）。

## 🏗️ 项目架构

### 后端部署单元（8 常驻 + 1 按需）

| 部署单元 | 宿主机 / 容器端口 | 运行形态 | 子模块与主要能力 |
|----------|-------------------|----------|------------------|
| `waves-gateway` | 8080 / 8080 | JVM JAR | Spring Cloud Gateway 统一入口、会话鉴权转发、45 条路由 |
| `waves-auth` | 8092 / 8080 | Native + JVM | 登录/会话（Redis）、RBAC 权限中心、IAM 用户与角色 |
| `waves-base` | 8084 / 8080 | Native + JVM | 字典、店铺、多态 `SecretConfig` 密钥授权、汇率、素材中心（对象存储） |
| `waves-trade` | 8094 / 8080 | Native + JVM | 薄壳聚合 `waves-trade/{goods,order}`：商品中心、SPU 渠道刊登、销售订单、履约单、包裹 |
| `waves-supply-chain` | 8095 / 8080 | Native + JVM | 薄壳聚合 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`：库存/渠道库存/成本、采购、调拨 DDD 三聚合、物流、结算 |
| `waves-connector` | 8090 / 8080 | JVM JAR | 原 `waves-order-sync`，含 `sync-spi` / `sync-platform-{medusa,mock,amazon}` / `sync-app`：拉单、库存上报、回写、刊登回调与密钥同步 |
| `waves-stats` | 8089 / 8080 | Native + JVM | 消费领域事件构建实时投影（PostgreSQL + Redis），提供经营总览与趋势看板 |
| `waves-task` | 8091 / 8080 | JVM JAR | 异步任务中心、注解驱动动态模板导入/导出（本地/S3 对象存储） |
| `waves-demo` | 8093 / 8093 | JVM JAR（按需） | Demo 场景编排器与数据重置 |

### 共享、契约与测试模块

| 模块 | 类型 | 说明 |
|------|------|------|
| `waves-common` | 共享库 | 实体基类 / `AggregateRoot`、枚举、`ResponseDto`（`unwrapOrThrow`）、错误码、`GlobalExceptionHandler`、`DynamicFeignUrlInterceptor`、领域事件、对象存储双驱动底座、`WavesCommonRuntimeHints` |
| `waves-logging-starter` | 共享库 | 结构化 JSON 日志（`traceId`）、HTTP / Kafka 日志拦截器与 `WavesLoggingRuntimeHints` |
| `waves-eventing` | 共享库 | Transactional Outbox、Kafka 发布/消费自动配置、DLT 归档与 `/api/ops/*` 管理端点、`WavesEventingRuntimeHints` |
| `clients/` | 契约目录 | `base-client`、`goods-client`、`inventory-client`、`logistics-client`、`settlement-client` |
| `waves-test` | 测试模块 | E2E 集成与持久化冒烟套件（14 组 `@Tag("integration")` 含 4 组 `@Tag("smoke")` + 3 组 `@Tag("db-smoke")`） |
| `waves-frontend` | 前端工程 | React 19 管理端，独立 pnpm 工程 |

### 依赖原则

- **同步调用**：调用方只依赖目标域的 `clients/*-client` 模块，通过 OpenFeign 调用，不依赖服务实现；单体内回环走 `127.0.0.1:8080`，跨服务默认走 Docker DNS `:8080`，支持 `DynamicFeignUrlInterceptor` 运行期覆盖。
- **异步事件**：`waves-common` 定义 `DomainEvent` / `EventPublisher`，`waves-eventing` 提供 Outbox + Kafka 适配（topic 名为事件类名）；业务代码禁止直接注入 `KafkaTemplate`。
- **模块化单体边界**：7 个领域子模块的 `jar` 任务均排除 `application*.properties`/`yml`，仅由薄壳启动模块（`waves-trade` / `waves-supply-chain`）持有单一配置与多流 Flyway。
- **统一入口**：前端只经 `/api/*` 访问网关；开发态由 Vite 代理，生产态由 Nginx 反代。

### 技术栈

| 技术 | 版本 / 说明 | 用途 |
|------|-------------|------|
| JDK / Bytecode | JDK 25（字节码目标 21） | 编译与运行环境（兼容 Kotlin 2.1.20） |
| Kotlin | 2.1.20 | 后端开发语言 |
| Spring Boot / Cloud | 3.4.2 / 2024.0.0 | 应用框架、Gateway / OpenFeign |
| Gradle | 9.6.1（`./gradlew`） | 单根多模块构建、增量编译与测试 |
| GraalVM CE Native | 25（`-Os` 双轨） | 5 个常驻核心单元镜像与亚秒级启动 |
| PostgreSQL / Flyway | 16 / 多流迁移 | `db` profile 持久化（7 个独立库，`ddl-auto=validate`） |
| Redis | 7 | 会话存储、防爆破锁定、统计读缓存与定时任务分布式锁 |
| Kafka | KRaft 单节点 | 领域事件总线（Outbox + 重试 + DLT 归档） |
| 对象存储 | 本地 / S3（RustFS） | 素材中心与异步任务导出文件 |
| React / TypeScript / Vite | 19 / 5.7 / 6（pnpm 11，Node 22） | 前端框架与构建 |
| Prometheus / Grafana / Tempo / Loki / Alloy | — | 指标、链路追踪、结构化日志聚合 |
| Kubernetes Helm + Flux CD | `deploy/helm/waves/`、`deploy/flux/` | GHCR 差异化发布与 GitOps 自动更新 |

## 📦 部署单元说明

### 1. `waves-auth`（认证与权限中心，8092/8080）
- 登录、登出、Redis 会话管理、连续失败防爆破锁定与解锁。
- 接收各服务 `PermissionReporter` 异步上报的 `BasePermission`，提供用户、角色、权限树 IAM 管理。

### 2. `waves-base`（基础数据与素材中心，8084/8080）
- 字典、店铺、汇率、多态 `SecretConfig`（变更经 `ShopSecretConfigChanged` 同步至 `waves-connector`）。
- 素材中心（基于零依赖双驱动对象存储底座与公开流式 Range 访问）。

### 3. `waves-trade`（交易模块化单体，8094/8080）
- **`waves-trade/goods`**：分类、属性定义/属性组、SPU、单品/组合 SKU、平台商品 Goods、SPU 维度渠道刊登与回调闭环。
- **`waves-trade/order`**：销售订单、履约单、包裹、取消级联释放库存与发货应收事件。

### 4. `waves-supply-chain`（供应链模块化单体，8095/8080）
- **`waves-supply-chain/inventory`**：仓库、四量库存、出入库单、不可变流水、渠道逻辑库存分配与加权平均成本（CQRS）。
- **`waves-supply-chain/purchase`**：供应商、采购单、收货单、采购退货、成本分析与费用调价。
- **`waves-supply-chain/transfer`**：DDD 三聚合（`TransferPlan` / `TransferOrder` / `TransferFulfillment` 与箱），跨聚合异步事件联动。
- **`waves-supply-chain/logistics`**：物流渠道、运费模板/计算、运单轨迹、多包裹货件与签收完成事件。
- **`waves-supply-chain/settlement`**：结算单、结算明细、收付款、账期、对账单与各类结算请求幂等消费。

### 5. `waves-connector`（渠道连接中心，8090/8080，原 `waves-order-sync`）
- 多子模块插件架构：`sync-spi`、`sync-platform-medusa`、`sync-platform-mock`、`sync-platform-amazon`、`sync-app`。
- 承担外部平台拉单、可售库存上报、发货/取消回写、商品刊登执行与店铺授权密钥实时同步。

### 6. `waves-stats`（经营统计看板，8089/8080）
- 订阅订单、库存成本、结算、发货与调拨完成等 9 类事件，构建实时统计投影并提供看板查询接口。

### 7. `waves-task`（任务与导入导出中心，8091/8080）
- 异步任务管理、注解驱动（`@SheetModel` / `@SheetField`）模板派生与两步式预检查导入/导出。
- 支持本地磁盘与 S3 兼容对象存储（`S3TaskStorage`）。

### 8. `waves-gateway`（网关，8080/8080）
- Spring Cloud Gateway（WebFlux）统一入口，45 条路由（含 5 条 `/api/ops/waves-*` 运维路由），支持本地与 `docker` profile。

### 9. `waves-demo`（演示编排器，8093/8093，按需）
- 按需叠加 `deploy/docker-compose.demo.yml` 启动，驱动端到端演示流量与场景重置。

## 🔄 核心业务流程

- **采购入库**：采购单 → 收货单确认 → 自动入库单确认 → 库存可用增加 → 发布 `PurchaseInboundSettlementRequested` → 结算明细归集。
- **销售履约**：平台拉单（`waves-connector` → `PlatformOrderReceived`）→ 销售订单（`waves-trade`）→ 履约锁库与包裹交接（`waves-supply-chain`）→ 运单与应收结算事件。
- **调拨 DDD 流程**：`TransferPlan`（额度）→ `TransferOrder`（确认）→ `TransferFulfillment`（下发/装箱/分批交运）→ `ShipmentCompleted` → 目标仓签收与在途转可用。
- **实时经营看板**：交易与供应链领域事件 → `waves-stats` 投影落库与 Redis 缓存 → 前端仪表盘查询。

## 💾 数据与配置

- **默认 `in-memory`**：启动单元默认激活 `in-memory`，数据驻留堆内。
- **`db` profile（7 个独立 PostgreSQL database）**：`waves_auth`、`waves_base`、`waves_trade`、`waves_supply_chain`、`waves_connector`、`waves_stats`、`waves_task`，统一 `ddl-auto=validate`。
- **迁移目录与多流历史表**：SQL 统一保留在 `db/migration/waves-<domain>/V*.sql`；`waves-trade` 与 `waves-supply-chain` 使用各自独立的 `flyway_<domain>_schema_history` 表；Outbox 与 DLT 表由 `waves-eventing` 自动迁移（`flyway_outbox_schema_history`、`flyway_dlt_schema_history`）。

## ✅ 测试与验证

```bash
# 全仓单测 + JaCoCo 覆盖率门禁
./gradlew test jacocoTestReport :waves-test:testClasses
python3 .github/scripts/jacoco-summary.py

# 前端校验
cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test

# E2E 与 db-smoke（先起 compose + docker-compose.e2e.yml）
./gradlew :waves-test:test -PtestTags=smoke
./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=all
./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true
```

## 🚀 构建与部署

```bash
# 构建镜像（无需前置 base 镜像或 maven-settings.xml）
./scripts/docker-build.sh --all
# JVM 默认全栈
docker compose -f deploy/docker-compose.yml up -d
# 5 个核心服务启用 GraalVM Native Image 双轨
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build
```

生产环境通过 GitHub Actions 推送 `v*` 标签触发差异化构建并发布至 GHCR（同步可选阿里云 ACR），结合 `deploy/helm/waves/` 与 `deploy/flux/` 完成零扰动滚动升级。

## 🎯 项目特点与当前限制

### 优点
1. **模块化单体与清晰边界**：在保持 7 个领域库独立模块边界的同时，收敛为 8 个常驻部署单元，大幅降低 Native 编译耗时、镜像体积与稳态内存。
2. **契约与事件解耦**：OpenFeign 契约隔离（`clients/*-client`）+ Transactional Outbox + Kafka 事件重试与 DLT 归档重放面板。
3. **全栈可观测性与鉴权闭环**：RBAC 会话认证、防爆破锁定、Prometheus + Grafana + Tempo + Loki 全链路追踪与结构化日志均已落地。
4. **Gradle 9.6.1 + 差异化发布**：增量编译、Build Cache、CI 差异测试与 Helm 按服务锁定 `image.tag` 零扰动升级。

### 当前限制
1. **默认不持久化**：本地默认 `in-memory`，持久化需切换 `db` profile 并准备 PostgreSQL/Redis。
2. **部分服务单副本约束**：`waves-connector`（定时拉单）与 `waves-supply-chain`（渠道库存定时对账）已接入 Redis 分布式锁支持多副本扩缩容（Helm 默认保持 `replicas: 1`）；`waves-task` 在使用本地 PVC 存储时仍需保持 `replicas: 1`。
3. **最终一致性**：跨服务联动依赖 Kafka 异步事件，无分布式强事务。
4. **无服务发现/配置中心**：服务地址通过配置文件与环境变量注入。

## 📁 文件结构

```
waves-projects/
├── settings.gradle.kts              # 29 个 Gradle 子项目统一聚合入口
├── build.gradle.kts                 # 公共配置、字节码 21 与按需 Native 门控
├── gradle/                          # Version Catalog (libs.versions.toml) 与 Wrapper
├── gradlew / gradlew.bat            # Gradle Wrapper (9.6.1)
├── waves-common/                    # 共享实体、DTO、错误码、事件、对象存储、RuntimeHints
├── waves-logging-starter/           # 结构化日志、HTTP/Kafka 日志拦截与 RuntimeHints
├── waves-eventing/                  # Outbox、Kafka 适配、DLT 归档与 /api/ops/* 端点
├── clients/                         # OpenFeign 契约聚合目录
│   ├── base-client/
│   ├── goods-client/
│   ├── inventory-client/
│   ├── logistics-client/
│   └── settlement-client/
├── waves-auth/                      # 认证与 RBAC（Native + JVM，8092/8080）
├── waves-base/                      # 基础数据与素材中心（Native + JVM，8084/8080）
├── waves-trade/                     # 交易启动薄壳（Native + JVM，8094/8080）
│   ├── goods/                       # 商品领域库（:waves-trade:goods）
│   └── order/                       # 订单领域库（:waves-trade:order）
├── waves-supply-chain/              # 供应链启动薄壳（Native + JVM，8095/8080）
│   ├── inventory/                   # 库存领域库（:waves-supply-chain:inventory）
│   ├── purchase/                    # 采购领域库（:waves-supply-chain:purchase）
│   ├── transfer/                    # 调拨领域库（:waves-supply-chain:transfer）
│   ├── logistics/                   # 物流领域库（:waves-supply-chain:logistics）
│   └── settlement/                  # 结算领域库（:waves-supply-chain:settlement）
├── waves-connector/                 # 渠道连接中心（JVM，8090/8080，原 waves-order-sync）
│   ├── sync-spi/
│   ├── sync-platform-medusa/
│   ├── sync-platform-mock/
│   ├── sync-platform-amazon/
│   └── sync-app/
├── waves-stats/                     # 经营统计与实时投影（Native + JVM，8089/8080）
├── waves-task/                      # 异步任务与导入/导出（JVM，8091/8080）
├── waves-gateway/                   # API 网关（JVM，8080/8080）
├── waves-demo/                      # 演示编排器（JVM，8093/8093，按需）
├── waves-test/                      # E2E 与 db-smoke 测试套件
├── waves-frontend/                  # React 管理端（独立 pnpm 工程）
├── db/                              # 7 库初始化脚本与 12 个域 Flyway 迁移目录
├── deploy/                          # Compose 编排、Helm Chart、Flux CD、可观测性与 Medusa
│   ├── docker-compose.yml           # 默认 JVM 全栈编排
│   ├── docker-compose.native.yml    # 5 个服务 GraalVM Native 覆盖
│   ├── docker-compose.e2e.yml       # E2E / db-smoke 覆盖
│   ├── docker-compose.demo.yml      # waves-demo 叠加编排
│   ├── docker-compose.storage.yml   # 本地 RustFS 对象存储叠加编排
│   ├── docker-compose.kafka.yml     # 仅 Kafka（混合调试）
│   ├── docker-compose.medusa-sync.yml
│   ├── helm/waves/                  # Kubernetes Helm Chart
│   ├── flux/                        # Flux CD GitOps 清单
│   ├── observability/               # Prometheus / Grafana / Loki / Tempo / Alloy
│   └── medusa/                      # Medusa 联调文档与配置
├── docs/                            # 架构、迁移规范、试点报告与运维手册
└── scripts/                         # Docker 构建与 Demo 脚本
```

## 📚 设计文档

详见 [README.md § 设计文档](README.md#设计文档)。

## 📞 联系方式

- 项目地址：<https://github.com/3mol/waves-projects>
- 问题反馈：<https://github.com/3mol/waves-projects/issues>

---

**项目版本**：0.0.1-SNAPSHOT

**项目状态**：开发中
