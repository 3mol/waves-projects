# 阶段 3 · 第 5 站：外部渠道集成中枢（`waves-order-sync` 多模块重构）与 Medusa v2 全闭环技术方案

> 状态：规划定稿待实施（2026-12-26）
>
> 基准：`main`（`f49d653`，含 PR #131 Medusa v2 订单增量拉取与 PR #132 前端 OOM 修复）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 3 第 1–4 站、演示模式 `waves-demo` 及 11 服务 GraalVM Native Image 迁移均已完成；本站将 `waves-order-sync` 升级为外部渠道集成中枢，统一以 Kafka 与 Waves ERP 异步解耦、以 PostgreSQL 16 `JSONB` 留存第三方原始模型支持随时重放，并以零修改 Medusa 源码的方式打通 Medusa v2 双向 5 大能力全闭环）

---

## 1. 背景、职责重定义与核心架构决策

PR #131 已打通 **Medusa v2 → `waves-order-sync` → Kafka → `waves-order`** 的单向订单增量拉取，但当前 `waves-order-sync` 的定位仍停留在单一“拉单服务”，存在四项架构与能力缺口：

1. **平台实现与宿主应用耦合在单一 Maven 模块**：`impl/mock`、`impl/amazon`、`impl/medusa` 与调度、Kafka、JPA、Controller 混在 `waves-order-sync` 单模块中，后续接入 Shopify、eBay、Amazon SP-API 或其他第三方商城时边界不清晰，依赖也难以按平台隔离。
2. **与 Waves ERP 仍残留同步 Feign 耦合**：`MockOrderSynchronizer` 的 `PlatformSkuPoolLoader` 仍依赖 `clients/goods-client`（`GoodsFeignClient.listOnSaleGoods()`）同步拉取在售刊登，尚未实现 100% Kafka 异步解耦。
3. **缺少第三方原始模型留存与重放能力**：当前拉取的 Medusa 订单直接被映射为精简的 `PlatformOrder` 并投递 Kafka，未建模字段（如收货地址、税费、买家备注、促销折扣、原始行项目 ID 等）在映射阶段即丢失。未来当 ERP 扩展字段或修复映射 bug 时，无法从本地重放历史订单或商品。
4. **仅覆盖单向拉单，双向闭环尚不完整**：缺少外部商品拉取、Medusa 可售库存回传、物流跟踪号（Tracking Number）回写以及取消订单回传四项核心能力，且 `InventoryReportService.resolveReporter(platform)` 仅按 `SalesPlatform` 路由，无法区分同属 `INDEPENDENT` 的 `WAVESSHOP` 与 `MEDUSA`。

### 1.1 职责重定义与向后兼容原则

**新定位**：`waves-order-sync` 升级为 **Waves ERP 与外部第三方系统之间的统一渠道集成中枢（Channel Integration Hub）**，对外屏蔽所有第三方平台的协议、鉴权、分页、限流与异构数据结构差异，对内统一通过 **Kafka 领域事件** 与 ERP 各业务域异步通信。

**向后兼容原则（零破坏现有基础设施）**：

- 服务名保持 `waves-order-sync`，宿主机端口保持 `8090` / 容器与 `db` profile 内部端口保持 `8080`。
- 独立数据库保持 `waves_order_sync`（复用现有 `waves-postgres`）。
- 网关路由前缀保持 `/api/sync/**` 与 `/api/ops/waves-order-sync/**`。
- 最终 Docker 镜像名 / Native 二进制名保持 `waves-order-sync`，兼容现有 Compose、Demo 栈、`waves-test` E2E 与 GHCR 发布流水线。

### 1.2 核心架构决策

1. **多模块按平台物理隔离**：将 `waves-order-sync/` 重构为纯聚合目录（与 `clients/` 同构），拆出 `sync-spi`、`sync-platform-medusa`、`sync-platform-mock`、`sync-platform-amazon` 与 `sync-app`。平台适配器模块只依赖 `sync-spi`，严禁引入 Kafka / JPA / Feign 或任何 Waves 业务模块。
2. **100% Kafka 解耦 ERP（移除 `clients/goods-client`）**：`sync-app` 消费 `waves-goods` 已投产的 `GoodsListingChanged` 事件维护本地轻量读镜像 `local_goods_listing`（`MockOrderProperties.skuPool` 仍可优先覆盖），彻底移除 `waves-goods-client` 依赖。此后 `waves-order-sync` 与 Waves 各业务服务之间**零同步 Feign 调用**。
3. **PostgreSQL 16 原生 `JSONB` 持久化第三方原始模型（替代引入 MongoDB）**：
   - 在现有 `waves_order_sync` 库内使用 `JSONB` 存储异构第三方原始商品与订单文档，配合 `GIN (raw_payload jsonb_path_ops)` 索引。
   - 无需新增 MongoDB 容器、驱动、备份与 Native Image 适配成本；更重要的是可在**同一 PostgreSQL 本地事务**中原子提交「原始文档 + 同步游标 + Transactional Outbox 事件」，彻底杜绝跨库双写不一致与丢单。详细对比见第 4 节。
4. **两阶段 ELT 留存与可重放架构（Raw Staging → Projection / Replay）**：
   - **Stage 1（Raw Staging）**：先将第三方原始 JSON 文档原样落库（`external_order_document` / `external_product_document`）并推进游标。
   - **Stage 2（Projection & Replay）**：由平台纯函数 Mapper 从 `JSONB` 原始文档解析出规范模型，经 `waves-order-sync` 的 Transactional Outbox 发布 Kafka 事件。任何映射规则变更或下游修复后，可直接按条件从本地重放，无需重新请求第三方 API。
5. **店铺级 SPI 路由（防同平台多店铺串台）**：所有 Inbound / Outbound SPI 接口统一按 `(salesPlatform, shopCode)` 匹配（`supports(platform, shopCode)`），彻底隔离同属 `SalesPlatform.INDEPENDENT` 的 `WAVESSHOP` 与 `MEDUSA`。
6. **零修改 Medusa 源码**：全部 5 项能力均调用 Medusa v2.25.5 原生 Admin REST API（Secret API Key Basic Auth），直接复用 PR #131 发布的 `ghcr.io/3mol/medusa-dtc-starter:latest` 镜像（Storefront 已支持渲染 `fulfillments.labels[].tracking_number`）。

### 1.3 端到端架构总图

```mermaid
flowchart TB
    subgraph External["外部第三方平台（按平台独立子模块）"]
        MED["Medusa v2 商城<br/>(Admin API :9000 / Storefront :8000)"]
        AMZ["Amazon SP-API<br/>(占位模块)"]
        MOCK["Mock 平台<br/>(联调 / Demo / E2E)"]
    end

    subgraph Hub["waves-order-sync :8090 / 容器 :8080（渠道集成中枢）"]
        direction TB
        subgraph Adapters["平台适配器层（仅依赖 sync-spi）"]
            PM["sync-platform-medusa"]
            PA["sync-platform-amazon"]
            PK["sync-platform-mock"]
        end

        SPI["sync-spi<br/>5 大抽象接口 + Raw Document + Mapper + 异常分层"]

        subgraph App["sync-app（宿主运行时）"]
            SCHED["调度 / 重放引擎 / REST 管理台"]
            PG["PostgreSQL 16 (waves_order_sync)<br/>external_*_document (JSONB + GIN)<br/>order_sync_cursor / writeback 台账<br/>local_goods_listing / outbox_event / dead_letter_event"]
        end

        PM --> SPI
        PA --> SPI
        PK --> SPI
        App --> SPI
        App --> Adapters
        SCHED <--> PG
    end

    subgraph Kafka["Kafka 事件总线（100% 异步解耦，零 Feign）"]
        T_PROD["PlatformProductSynced"]
        T_ORD["PlatformOrderReceived"]
        T_GLIST["GoodsListingChanged"]
        T_INV["SellableInventoryReportRequested"]
        T_TRK["SalesPackageHandedOver"]
        T_CAN["SalesOrderCancelled"]
    end

    subgraph ERP["Waves ERP 核心业务域"]
        G["waves-goods :8081<br/>(Outbox + 新增 DLT)"]
        O["waves-order :8082<br/>(Outbox + DLT)"]
        I["waves-inventory :8086<br/>(Outbox + DLT)"]
    end

    MED <--> PM
    AMZ <--> PA
    MOCK <--> PK

    App -->|"① 获取商品"| T_PROD --> G
    App -->|"② 获取订单"| T_ORD --> O
    G -->|"本地刊登镜像"| T_GLIST --> App
    I -->|"③ 上报可售库存"| T_INV --> App
    O -->|"④ 上报物流跟踪号"| T_TRK --> App
    O -->|"⑤ 取消订单"| T_CAN --> App
```

---

## 2. 多模块 Maven 架构设计（按平台分模块隔离）

### 2.1 目录结构（单层聚合，与 `clients/` 同构）

沿用本仓 `clients/` 聚合目录模式——根目录无 `pom.xml`，`waves-order-sync/pom.xml` 仅做 `<packaging>pom</packaging>` 纯聚合，天然满足 `.github/scripts/affected-modules.py` 的 `discover_modules` 扫描规则（一层子目录含 `pom.xml` 即自动识别为独立模块）：

```text
waves-order-sync/
├── pom.xml                       # 纯聚合 POM（不作任何子模块的 parent）
├── Dockerfile                    # JVM 双轨构建镜像（保持产物镜像名为 waves-order-sync）
├── Dockerfile.native             # GraalVM CE 25 Native Image 构建镜像
├── sync-spi/                     # SPI 抽象接口、规范 DTO、Raw 文档信封、游标/能力声明、异常体系
│   └── pom.xml
├── sync-platform-medusa/         # Medusa v2 适配器（5 大能力完整实现，零修改 Medusa 源码）
│   └── pom.xml
├── sync-platform-mock/           # Mock 平台适配器（兼容既有联调 / Demo / E2E）
│   └── pom.xml
├── sync-platform-amazon/         # Amazon SP-API 占位适配器（新平台接入范式）
│   └── pom.xml
└── sync-app/                     # Spring Boot 可运行宿主（调度、Kafka、PG JSONB、Outbox/DLT、REST、Native）
    └── pom.xml
```

### 2.2 模块依赖隔离铁律

```mermaid
flowchart LR
    SPI["sync-spi"]
    MED["sync-platform-medusa"]
    MOCK["sync-platform-mock"]
    AMZ["sync-platform-amazon"]
    APP["sync-app"]
    COMMON["waves-common"]
    EVENT["waves-eventing"]
    LOG["waves-logging-starter"]

    MED --> SPI
    MOCK --> SPI
    AMZ --> SPI
    APP --> SPI
    APP --> MED
    APP --> MOCK
    APP --> AMZ
    APP --> COMMON
    APP --> EVENT
    APP --> LOG
```

- **`sync-spi`**：仅允许极轻量基础依赖（`waves-common` 中仅枚举如 `SalesPlatform` 等，或只依赖 JDK / `jackson-annotations` / `slf4j`——实施时建议仅依赖 `waves-common` 的枚举/值对象契约或最小化引入，避免将 Web / JPA 传递到平台模块）。
- **`sync-platform-*`**：仅依赖 `sync-spi`、Spring HTTP Client（`RestClient` 或 `java.net.http.HttpClient`）及 Jackson。**严禁依赖 `waves-eventing`、`clients/*`、Spring Data JPA、Kafka 或任何 Waves 业务模块**。
  - 每个平台模块可独立单测（纯 Mock HTTP server / `MockRestServiceServer`），无需启动 Spring 上下文、DB 或 Kafka。
  - 未来新增 `sync-platform-shopify` / `sync-platform-ebay` 时，只需新增一个子模块并在 `sync-app/pom.xml` 引入依赖即可自动被 Spring 装配发现。
- **`sync-app`**：作为唯一可运行服务入口（包含 `WavesOrderSyncApplication`、`application*.properties`、`OrderSyncNativeConfiguration`），通过 `List<Platform*Puller>`、`List<Platform*Pusher>` 与 `List<External*DocumentMapper>` 自动收集所有平台 Bean 并按 `(salesPlatform, shopCode)` 动态路由。**明确不包含 `waves-goods-client` 或任何 `clients/*` 依赖。**

### 2.3 CI、Docker、Native Image 与 JaCoCo 接线

| 文件 / 流程 | 变更说明 |
|---|---|
| `.github/scripts/affected-modules.py` | `MODULES` 与 `ORDER` 将原 `waves-order-sync` 替换为 `waves-order-sync/sync-spi`、`waves-order-sync/sync-platform-medusa`、`waves-order-sync/sync-platform-mock`、`waves-order-sync/sync-platform-amazon`、`waves-order-sync/sync-app`（按依赖序排列，`sync-app` 在最后） |
| `.ci/pom.xml` | 同步将 `../waves-order-sync` 替换为上述 5 个子模块路径 |
| `waves-order-sync/Dockerfile` | 构建阶段先按序 `./mvnw -f <submod>/pom.xml install -DskipTests` 安装 `sync-spi` 与 `sync-platform-*`，再构建 `sync-app`，产出 JAR 仍打包为 `waves-order-sync` 镜像 |
| `waves-order-sync/Dockerfile.native` | 构建阶段基于 `waves-native-base:local` 先 install `sync-spi` 与 `sync-platform-*`，再对 `sync-app` 执行 `-Pnative package`，产物二进制仍拷贝至 `/app/waves-order-sync` |
| `scripts/docker-build.sh` / `.github/workflows/release-images.yml` | **零改动**（继续引用 `waves-order-sync/Dockerfile*` 构建 `waves-order-sync` 镜像） |
| JaCoCo 行覆盖率门禁 | 5 个子模块均配置 JaCoCo 门禁；`sync-app` 保持 ≥ 91%，平台适配器模块建议 ≥ 85% |
| GraalVM Native Hints | 所有平台 DTO、Properties 与新增 `waves-common` 领域事件统一注册至 `OrderSyncNativeConfiguration` / `OrderNativeConfiguration` / `GoodsNativeConfiguration` / `WavesCommonRuntimeHints`，并补齐单测 |

---

## 3. 统一抽象接口体系（`sync-spi`）

### 3.1 基础契约与店铺级路由

```kotlin
enum class PlatformCapability {
    PULL_PRODUCTS,
    PULL_ORDERS,
    PUSH_TRACKING,
    PUSH_SELLABLE_STOCK,
    PUSH_ORDER_CANCEL,
}

/**
 * 通用增量拉取游标。
 * opaqueToken 供 cursor-based API（如 Shopify link cursor / Amazon NextToken）扩展使用。
 */
data class SyncCursor(
    val timestamp: Instant? = null,
    val lastId: String? = null,
    val opaqueToken: String? = null,
)

/**
 * 所有平台能力端口的公共身份与路由基类。
 * 强制以 (platform, shopCode) 双维度匹配，避免同属 INDEPENDENT 的多店铺（如 WAVESSHOP 与 MEDUSA）串台。
 */
interface PlatformAdapterPort {
    val platform: SalesPlatform
    val enabled: Boolean
    val adapterName: String
        get() = javaClass.simpleName

    fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        this.platform == platform
}
```

> 说明：`Medusa*` 适配器覆写 `supports(platform, shopCode)` 为 `platform == SalesPlatform.INDEPENDENT && shopCode.equals(props.shopCode, ignoreCase = true)`。对于 `Mock*` 适配器，仅在无专属平台适配器命中且自身启用时作为兜底（与既有 `InventoryReportService` 策略一致）。

### 3.2 获取数据（2 组 Inbound 接口：Raw Document + Mapper 两段分离）

#### 能力 1：获取商品（`PlatformProductPuller` + `ExternalProductDocumentMapper`）

```kotlin
data class RawExternalProduct(
    val externalProductId: String,
    val externalUpdatedAt: Instant?,
    val rawPayloadJson: String,             // 第三方原始 JSON 原样留存，不丢任何未建模字段
    val statusHint: String? = null,
    val skuHints: List<String> = emptyList(),
)

data class ProductPullBatch(
    val documents: List<RawExternalProduct>,
    val nextCursor: SyncCursor? = null,
    val hasMore: Boolean = false,
)

interface PlatformProductPuller : PlatformAdapterPort {
    val shopCode: String
    val adapterKey: String
    fun pullProducts(cursor: SyncCursor?, limit: Int): ProductPullBatch
}

/** 规范化外部商品（按 Variant SKU 展开，1 个 Product 可映射 0..N 个 ExternalProduct） */
data class ExternalProduct(
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val externalProductId: String,
    val externalVariantId: String,
    val platformSku: String,
    val title: String,
    val variantTitle: String? = null,
    val status: String,                     // 如 PUBLISHED / DRAFT / ARCHIVED
    val currencyCode: String? = null,
    val listPrice: BigDecimal? = null,
    val attributes: Map<String, String> = emptyMap(),
    val updatedAt: Instant? = null,
)

/** 纯函数：从持久化在 PostgreSQL JSONB 中的原始文档解析规范商品，无 IO 副作用 */
interface ExternalProductDocumentMapper : PlatformAdapterPort {
    val mapperVersion: Int
    fun map(shopCode: String, rawPayloadJson: String): List<ExternalProduct>
}
```

#### 能力 2：获取订单（`PlatformOrderPuller` + `ExternalOrderDocumentMapper`）

演进自现有 `OrderSynchronizer`，将“拉取原始 JSON”与“业务映射”彻底分离：

```kotlin
data class RawExternalOrder(
    val externalOrderId: String,
    val externalCreatedAt: Instant?,
    val externalUpdatedAt: Instant?,
    val rawPayloadJson: String,             // 第三方订单原始 JSON 原样落库 JSONB
    val statusHint: String? = null,
    val paymentStatusHint: String? = null,
)

data class OrderPullBatch(
    val documents: List<RawExternalOrder>,
    val nextCursor: SyncCursor? = null,
    val hasMore: Boolean = false,
)

interface PlatformOrderPuller : PlatformAdapterPort {
    val shopCode: String
    val adapterKey: String
    fun pullOrders(cursor: SyncCursor?, limit: Int): OrderPullBatch
}

data class ExternalOrderItem(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val externalLineItemId: String? = null,
)

data class ExternalOrder(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val currencyCode: String? = null,
    val items: List<ExternalOrderItem>,
    val placedAt: LocalDateTime,
)

sealed interface OrderMapResult {
    data class Mapped(val order: ExternalOrder) : OrderMapResult
    data class Skipped(val reason: String) : OrderMapResult
}

/** 纯函数：支持从 JSONB 随时重放（例如未来扩展收货地址/税费/买家信息时只需升级 mapperVersion 并触发 Replay） */
interface ExternalOrderDocumentMapper : PlatformAdapterPort {
    val mapperVersion: Int
    fun map(shopCode: String, rawPayloadJson: String): OrderMapResult
}
```

### 3.3 上报数据（3 个 Outbound 接口）

#### 能力 3：上报订单物流跟踪号（`PlatformTrackingPusher`）

```kotlin
data class TrackedItem(
    val platformSku: String,
    val quantity: Int,
)

data class PushTrackingCommand(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val fulfillmentOrderCode: String,
    val packageCode: String,
    val shipmentCode: String,
    val channelCode: String,
    val trackingNo: String,
    val trackingUrl: String? = null,
    val existingExternalFulfillmentId: String? = null,  // 断点续传：避免两步回写重复创建 Fulfillment
    val items: List<TrackedItem>,
)

enum class TrackingWriteStage {
    FULFILLMENT_CREATED,
    SHIPPED,
}

data class TrackingPushReceipt(
    val adapterName: String,
    val externalFulfillmentId: String,
    val externalShipmentId: String? = null,
    val stage: TrackingWriteStage,
    val message: String,
)

interface PlatformTrackingPusher : PlatformAdapterPort {
    fun pushTracking(command: PushTrackingCommand): TrackingPushReceipt
}
```

#### 能力 4：上报可售库存（`PlatformInventoryPusher`，演进自现有 `InventoryReporter`）

```kotlin
data class PushInventoryCommand(
    val reportRequestId: String,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val forceReport: Boolean,
)

data class InventoryPushReceipt(
    val adapterName: String,
    val externalRequestId: String,
    val message: String,
)

interface PlatformInventoryPusher : PlatformAdapterPort {
    fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt
}
```

#### 能力 5：取消订单（`PlatformOrderCancelPusher`）

```kotlin
data class PushOrderCancelCommand(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val reason: String? = null,
)

data class OrderCancelPushReceipt(
    val adapterName: String,
    val externalOrderId: String,
    val alreadyCancelled: Boolean = false,
    val message: String,
)

interface PlatformOrderCancelPusher : PlatformAdapterPort {
    fun pushOrderCancel(command: PushOrderCancelCommand): OrderCancelPushReceipt
}
```

### 3.4 异常语义分层

| 异常类型 | 触发场景 | `sync-app` 处理策略 |
|---|---|---|
| `PlatformRetryableException` | 网络超时、连接重置、HTTP `429`（限流）、`5xx` | 上抛给 Kafka `DefaultErrorHandler`，自动退避重试 3 次后归档至 `dead_letter_event`，可经 `/ops/events` 重放 |
| `PlatformPermanentException` | SKU 在第三方不存在、订单已发货不可取消、HTTP `4xx` 参数校验失败 | 台账表（`inventory_report_record` / `fulfillment_writeback_record` / `order_cancel_writeback_record`）明确记录 `FAILED` 与原因并 ACK，避免无意义重试打满队列；人工修正数据后可经管理台重试按钮再次触发 |

---

## 4. 第三方原始文档持久化（PostgreSQL `JSONB`）与可重放机制

### 4.1 选型评估：PostgreSQL 16 `JSONB` vs MongoDB

| 评估维度 | PostgreSQL 16 `JSONB`（推荐） | 引入 MongoDB |
|---|---|---|
| **异构文档存储** | ✅ 原生二进制解析态 `JSONB`，支持嵌套数组/对象、动态字段，Medusa/Shopify/Amazon 无需改表 | ✅ 原生 BSON 文档 |
| **文档检索与索引** | ✅ 原生 **GIN 索引（`jsonb_path_ops`）** + `@>` / `?` / `->` / `->>` / `jsonb_path_query`，覆盖运营排障、按外部字段反查与条件重放 | ✅ 原生二级索引与聚合管道 |
| **ACID 事务一致性** | ✅ **核心优势**：可在同一本地 PG 事务内原子提交「原始文档 + 同步游标 + `outbox_event`」，零丢单、零跨库双写 | ❌ 与 PG 跨库无原生 ACID 事务，游标推进与文档落库/Outbox 易出现不一致 |
| **基础设施与运维** | ✅ **零新增组件**，直接复用现有 `waves-postgres` 与 `waves_order_sync` 库，Flyway 统一管理 Schema | ❌ 需新增 MongoDB 容器、备份/监控、连接池与独立鉴权体系 |
| **内存与 GraalVM Native** | ✅ 无新增驱动与反射负担，契合当前 11 服务 Native 低内存目标 | ❌ 额外引入容器常驻内存与 Spring Data MongoDB AOT 反射适配成本 |
| **双 Profile 架构一致性** | ✅ 天然保持 `in-memory`（`ConcurrentHashMap`）/ `db`（JPA + Flyway）双实现一致 | ❌ 需额外维护第三套存储 Profile |

**结论**：在千万级文档以内（绝大多数 ERP 渠道对接场景），**PostgreSQL 16 `JSONB` 完全胜任文档型原始数据持久化，且事务一致性与运维简洁度显著优于 MongoDB，无需引入 MongoDB。**

### 4.2 两阶段留存与重放生命周期

```mermaid
flowchart LR
    API["第三方 Admin API"] --> PULL["Platform*Puller<br/>拉取 Raw JSON"]
    PULL --> TX["同一 PG 本地事务 (waves_order_sync)"]
    subgraph TX["原子提交"]
        DOC["Upsert external_*_document (JSONB)<br/>计算 SHA-256 payload_hash"]
        CUR["推进 order_sync_cursor"]
        MAP["纯函数 Mapper 解析 JSONB"]
        OUT["写入 outbox_event<br/>(PlatformOrderReceived / PlatformProductSynced)"]
    end
    TX -->|"afterCommit 投递"| K["Kafka"]
    K --> ERP["waves-order / waves-goods"]

    REPLAY["人工/批量 Replay API<br/>(字段扩展 / 修复 Mapper / 补建 SKU 后)"] --> MAP2["重读本地 JSONB 原文<br/>用最新 Mapper 重新解析"]
    MAP2 --> OUT2["写 outbox_event +<br/>replay_count++ / last_replayed_at"]
    OUT2 --> K
```

**文档状态机（`projection_status`）**：

- `RAW_SAVED`：原始 JSON 已落库，尚未执行映射投递（如异常中断恢复前）。
- `PUBLISHED`：已成功映射并写入 `outbox_event` 投递至 Kafka（记录 `target_event_id`、`mapped_code` 与 `mapper_version`）。
- `SKIPPED`：按业务规则主动跳过（例如取消态订单、未付款态订单、无 SKU 的草稿商品），保留 `last_error` 说明原因，**原文完整保留**——日后若调整过滤条件（如允许某支付态），直接批量重放即可补录。
- `FAILED`：映射阶段抛错（如 JSON 结构变更导致解析失败），原文保留，修复 Mapper 后一键重放恢复。

**变更检测（`payload_hash`）**：

- 对 `raw_payload` 计算规范化 SHA-256（`payload_hash`）。
- 增量拉取遇到同一 `(shop_code, external_id)` 时：
  - 若 `payload_hash` 未变化且 `projection_status == PUBLISHED` → 跳过重复投递，仅刷新 `last_fetched_at`；
  - 若 `payload_hash` 变化 → 覆盖更新 `raw_payload` 与 `payload_hash`，重新执行映射与投递。
- 重放 API 支持 **`forceReplay=true`**：忽略 `payload_hash` 去重，强制使用当前最新 `mapperVersion` 重新解析并投递 Kafka。
- 下游幂等保障：
  - `waves-order` 按 `salesOrderCode` 幂等（未来若需在重放时覆盖补充收货地址/税费等新字段，只需在下游消费端扩展幂等更新逻辑即可，上游原始 JSON 始终完整）；
  - `waves-goods` 按 `(shopCode, platformSku)` 幂等 Upsert。

### 4.3 Hibernate 6 + GraalVM Native `JSONB` 映射规范

使用 Spring Boot 3.4 / Hibernate 6 原生内置的 `@JdbcTypeCode(SqlTypes.JSON)`，**不引入重型第三方 `hypersistence-utils`**，避免 Native Image 反射问题；字段直接声明为 `String` 保存原始 JSON 报文，防止“反序列化为强类型 DTO 再写回”丢失未知字段或改变数字精度（如价格小数位）：

```kotlin
@JdbcTypeCode(SqlTypes.JSON)
@Column(name = "raw_payload", nullable = false, columnDefinition = "jsonb")
var rawPayload: String = "{}"
```

- DDL 明确使用 `JSONB NOT NULL`，配合 GIN 索引 `CREATE INDEX idx_ext_order_doc_payload_gin ON external_order_document USING GIN (raw_payload jsonb_path_ops);`
- 常用查询示例（如按订单号或任意第三方嵌套属性反查）：
  ```sql
  SELECT id, external_order_id, projection_status, raw_payload->>'display_id' AS display_id
  FROM external_order_document
  WHERE shop_code = 'MEDUSA'
    AND raw_payload @> '{"payment_status": "captured"}';
  ```
- `in-memory` Profile 下直接以 `String` 存原始 JSON，`db` Profile 经 Hibernate 6 `PostgreSQLDialect` 在 `ddl-auto=validate` 下原生校验通过（在 Step 2 实施时纳入 `db-smoke` 回归）。

### 4.4 `waves-order-sync` 开启 Transactional Outbox

当前 `waves-order-sync` 的 `application-db.properties` 仅开启了 DLT 归档，尚未开启 Outbox。本次同步启用：

```properties
waves.eventing.outbox.enabled=true
```

`waves-eventing` 会通过 `OutboxSchemaMigrator`（已适配 GraalVM Native `NativeSafeFlywayLocations`）自动创建 `outbox_event` 表，确保「原始文档落库 + 游标推进 + `PlatformOrderReceived` / `PlatformProductSynced` 事件入队」在同一本地事务内原子提交。

---

## 5. 全链路 Kafka 事件契约与 ERP 侧接线（100% Kafka 解耦）

### 5.1 6 类事件完整矩阵

| # | 能力 | Kafka Topic | 消息 Key | Producer | Consumer | Outbox / DLT | 幂等键 |
|---|---|---|---|---|---|---|---|
| 1 | 获取商品 | `PlatformProductSynced`（**新增**） | `$shopCode:$platformSku` | `waves-order-sync` | `waves-goods` | Outbox + `PlatformProductSynced-dlt` | `(shopCode, platformSku)` |
| 2 | 获取订单 | `PlatformOrderReceived`（既有） | `platformOrderNo` | `waves-order-sync` | `waves-order` | Outbox + `PlatformOrderReceived-dlt` | `salesOrderCode` |
| 3 | 上报物流跟踪号 | `SalesPackageHandedOver`（**新增**） | `salesOrderCode` | `waves-order` | `waves-order-sync` | Outbox + `SalesPackageHandedOver-dlt` | `packageCode` |
| 4 | 上报可售库存 | `SellableInventoryReportRequested`（既有） | `$shopCode:$platformSku` | `waves-inventory` | `waves-order-sync` | Outbox + `SellableInventoryReportRequested-dlt` | `reportRequestId` + `reportVersion` |
| 5 | 取消订单 | `SalesOrderCancelled`（**新增**） | `salesOrderCode` | `waves-order` | `waves-order-sync` | Outbox + `SalesOrderCancelled-dlt` | `salesOrderCode` |
| 6 | 本地刊登镜像（去 Feign） | `GoodsListingChanged`（既有） | `relatedSkuCode ?: platformSku` | `waves-goods` | `waves-inventory` + `waves-order-sync`（**新增**） | Outbox + `GoodsListingChanged-dlt` | `(shopCode, platformSku)` |

### 5.2 新增事件 Payload 定义（`waves-common`）

1. **`PlatformProductSynced`**：
   ```kotlin
   data class PlatformProductSyncedPayload(
       val shopCode: String,
       val salesPlatform: SalesPlatform,
       val externalProductId: String,
       val externalVariantId: String,
       val platformSku: String,
       val title: String,
       val variantTitle: String? = null,
       val externalStatus: String,
       val currencyCode: String? = null,
       val listPrice: BigDecimal? = null,
       val sourceDocumentId: Long? = null,
   )
   ```
2. **`SalesPackageHandedOver`**：
   ```kotlin
   data class HandedOverItemPayload(
       val platformSku: String,
       val productSku: String,
       val quantity: Int,
   )

   data class SalesPackageHandedOverPayload(
       val salesOrderCode: String,
       val platformOrderNo: String,
       val salesPlatform: SalesPlatform,
       val shopCode: String,
       val fulfillmentOrderCode: String,
       val packageCode: String,
       val shipmentCode: String,
       val channelCode: String,
       val trackingNo: String,
       val handedOverAt: LocalDateTime,
       val items: List<HandedOverItemPayload>,
   )
   ```
3. **`SalesOrderCancelled`**：
   ```kotlin
   data class SalesOrderCancelledPayload(
       val salesOrderCode: String,
       val platformOrderNo: String,
       val salesPlatform: SalesPlatform,
       val shopCode: String,
       val reason: String? = null,
       val cancelledAt: LocalDateTime,
   )
   ```

### 5.3 ERP 侧关键消费与发布语义

#### A. `waves-goods` 消费 `PlatformProductSynced`（严守域不变量）

- **按 `(shopCode, platformSku)` 幂等 Upsert `Goods`**：
  - **新增刊登**：
    - 检查内部 `skuService.findBySkuCode(platformSku)`：若存在同码内部 SKU 且配置 `waves.goods.sync.auto-bind-sku=true`（默认可为 `false`，按需开启），则自动绑定 `relatedSkuCode = platformSku`；若外部状态为 `PUBLISHED/ON_SALE` 则置为 `ON_SALE`（同事务经 Outbox 发 `GoodsListingChanged`，自动触发渠道库存重算与可售上报）；
    - 若不存在对应内部 SKU，**严禁伪造脏 SPU/SKU**，统一以 `salesStatus = DRAFT`、`relatedSkuCode = null` 落库，严守 `GOODS_ON_SALE_REQUIRES_SKU` 约束，待运营关联产品 SKU 后上架。
  - **更新已存在刊登**：仅更新名称（`name`）、外部 ID（`salesId`）及外部下架/草稿联动，**绝不覆写运营已手工绑定的 `relatedSkuCode`**。
- **启用消费与 DLT 归档**：在 `waves-goods/src/main/resources/application.properties` 与 `application-db.properties` 中开启 `waves.eventing.consumer.enabled=true`、`waves.eventing.dlt.archive.enabled=true` 与 `waves.eventing.dlt.archive.topics=PlatformProductSynced-dlt`（直接复用现有网关 `/api/ops/waves-goods/**` 路由）。

#### B. `waves-order` 发布 `SalesPackageHandedOver`（包裹交接即触发）

- 选择在 `PackageService.handover` 触发，而非整单发齐或 `waves-logistics` 直接发事件：
  - `logisticsFeignClient.createShipment` 返回的 `ShipmentClientResponse` **已自带 `shipmentCode`、`trackingNo`、`channelCode`**（当前代码仅取了 `shipmentCode`，保留整个响应对象即可）。
  - 一个订单支持拆多履约单 / 多包裹，Medusa v2 原生支持一单多 Fulfillment / 多 Shipment。
  - `waves-order` 已启用 Transactional Outbox，且同时持有 `SalesOrder` 与 `Package`，同事务原子落库零双写、无跨服务循环调用。
- **明细映射规则**：从 `Package.items(skuCode, quantity)` 结合所属 `SalesOrder.items(platformSku, productSku, quantity)` 映射为 `HandedOverItemPayload`。1:1 场景直接映射；若同一 `productSku` 对应多个 `platformSku` 订单行，按订单行顺序与剩余未交接量确定性分摊。

#### C. `waves-order` 发布 `SalesOrderCancelled`（防回环保护）

- 在 `SalesOrderService.cancel` 确认无 `SHIPPED` 履约单、完成级联释放锁库并将状态置为 `CANCELLED` 后，同事务经 Outbox 发布 `SalesOrderCancelled`。
- **防回环保护**：`MedusaOrderDocumentMapper` 继承既有 PR #131 规则——遇到外部 `status == "canceled"` 的订单直接标为 `SKIPPED`（原文仍保留在 PG `JSONB` 中备查），不会反向重拉为新销售订单。

---

## 6. Medusa v2 平台模块（`sync-platform-medusa`）完整实现映射

> **零修改 Medusa 源码**：全部 5 项能力均调用 Medusa v2.25.5 原生 Admin REST API（Secret API Key Basic Auth），直接复用现有 `ghcr.io/3mol/medusa-dtc-starter:latest` 镜像（Storefront 已支持实时展示 `fulfillments.labels[].tracking_number`）。

| 能力 | SPI 接口实现 | Medusa v2 Admin REST API | 关键实现与幂等策略 |
|---|---|---|---|
| **① 获取商品** | `MedusaProductPuller` + `MedusaProductDocumentMapper` | `GET /admin/products?fields=id,title,status,updated_at,*variants,*variants.prices&order=updated_at&updated_at[gte]=...&limit=...&offset=...` | 按 `updated_at` 增量拉取原始 JSON 存 `external_product_document`；Mapper 展开 Variant（跳过无 SKU 项）；独立游标 `medusa:products:<shopCode>` |
| **② 获取订单** | `MedusaOrderPuller` + `MedusaOrderDocumentMapper` | `GET /admin/orders?fields=id,display_id,status,payment_status,currency_code,created_at,updated_at,*items&order=created_at&created_at[gte]=...&limit=...&offset=...` | 迁移 PR #131 实现；原文全量存 `external_order_document`（`JSONB`）；取消态或非允许支付态（默认 `authorized`/`captured`/`partially_captured`）记 `SKIPPED` 但原文不丢；独立游标 `medusa:orders:<shopCode>` |
| **③ 上报物流跟踪号** | `MedusaTrackingPusher` | ① `GET /admin/orders/{id}?fields=id,status,fulfillment_status,*items,*fulfillments,*fulfillments.items,*fulfillments.labels`<br/>② `POST /admin/orders/{id}/fulfillments`<br/>③ `POST /admin/orders/{id}/fulfillments/{ful_id}/shipments` | **两步协议 + 双重幂等**：创建 Fulfillment 时写入 `metadata: { waves_package_code, waves_shipment_code, waves_sales_order_code }`；Shipment 步骤写入 `labels: [{ tracking_number, tracking_url?, label_url: "" }]`。重放/超时恢复时优先复用本地 `external_fulfillment_id` 或反查远端 `metadata.waves_package_code`，**绝不重复创建 Fulfillment**；已含同 `tracking_number` 且 `shipped_at != null` 时直接幂等返回 `SHIPPED` |
| **④ 上报可售库存** | `MedusaInventoryPusher` | ① `GET /admin/stock-locations`<br/>② `GET /admin/inventory-items?sku={platformSku}&fields=id,sku,*location_levels`<br/>③ `POST /admin/inventory-items/{id}/location-levels`（无 level 时）或 `POST /admin/inventory-items/{id}/location-levels/{loc_id}`（已有时） | 未配置 `waves.sync.medusa.location-id` 时自动发现并缓存唯一/首个 Stock Location；精确匹配 `sku`（避免模糊匹配误伤）并短期缓存 `sku -> inventory_item_id`；SKU 不存在抛 `PlatformPermanentException` |
| **⑤ 取消订单** | `MedusaOrderCancelPusher` | ① `GET /admin/orders/{id}?fields=id,status,fulfillment_status,*fulfillments`<br/>② `POST /admin/orders/{id}/cancel` | 若已为 `canceled`，幂等返回 `alreadyCancelled = true`；若已存在已发货 Fulfillment（`shipped_at != null`），抛 `PlatformPermanentException` 交由人工介入；否则执行取消 |

### 6.1 可售库存回传口径（`stocked_quantity` vs `reserved_quantity`）

Medusa 前台可售量 = `stocked_quantity - reserved_quantity`。通过配置项 `waves.sync.medusa.inventory-mode` 支持两种策略：

- **`DIRECT_STOCKED`（默认，防超卖优先）**：直接设置 `stocked_quantity = sellableQty`。订单被 Waves 拉走、尚未完成履约回写前，两端可售量会短暂偏保守；履约回写创建 Fulfillment 后 Medusa 自动释放 `reserved_quantity`，库存即时对齐。
- **`ALIGN_AVAILABLE`（可选）**：设置 `stocked_quantity = sellableQty + currentReservedQty`，使 Medusa 前台可售数与 Waves 上报值严格相等（需注意在订单未回写前的短暂窗口内存在超卖风险）。

---

## 7. 数据库 Schema（Flyway `V3`）、双 Profile 与 DLT/可观测设计

### 7.1 `db/migration/waves-order-sync/V3__channel_hub_tables.sql`

复用既有 `V1`（`inventory_report_state` / `inventory_report_record`）与 `V2`（`order_sync_cursor`），新增 5 张表：

```sql
-- 1. 第三方原始订单文档（PostgreSQL JSONB，替代 MongoDB，支持 GIN 检索与本地重放）
CREATE TABLE IF NOT EXISTS external_order_document (
    id                  BIGSERIAL PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    adapter_name        VARCHAR(64)   NOT NULL,
    external_order_id   VARCHAR(128)  NOT NULL,
    external_created_at TIMESTAMP,
    external_updated_at TIMESTAMP,
    status_hint         VARCHAR(64),
    payment_status_hint VARCHAR(64),
    raw_payload         JSONB         NOT NULL,
    payload_hash        VARCHAR(64)   NOT NULL,
    projection_status   VARCHAR(32)   NOT NULL DEFAULT 'RAW_SAVED',
    mapper_version      INT           NOT NULL DEFAULT 1,
    mapped_order_code   VARCHAR(128),
    target_event_id     VARCHAR(128),
    replay_count        INT           NOT NULL DEFAULT 0,
    last_replayed_at    TIMESTAMP,
    last_error          TEXT,
    first_fetched_at    TIMESTAMP     NOT NULL DEFAULT NOW(),
    last_fetched_at     TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_ext_order_doc_shop_ext_id UNIQUE (shop_code, external_order_id)
);

CREATE INDEX IF NOT EXISTS idx_ext_order_doc_status_time
    ON external_order_document (shop_code, projection_status, last_fetched_at DESC);
CREATE INDEX IF NOT EXISTS idx_ext_order_doc_payload_gin
    ON external_order_document USING GIN (raw_payload jsonb_path_ops);

-- 2. 第三方原始商品文档（PostgreSQL JSONB）
CREATE TABLE IF NOT EXISTS external_product_document (
    id                  BIGSERIAL PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    adapter_name        VARCHAR(64)   NOT NULL,
    external_product_id VARCHAR(128)  NOT NULL,
    external_updated_at TIMESTAMP,
    status_hint         VARCHAR(64),
    raw_payload         JSONB         NOT NULL,
    payload_hash        VARCHAR(64)   NOT NULL,
    projection_status   VARCHAR(32)   NOT NULL DEFAULT 'RAW_SAVED',
    mapper_version      INT           NOT NULL DEFAULT 1,
    mapped_sku_count    INT           NOT NULL DEFAULT 0,
    replay_count        INT           NOT NULL DEFAULT 0,
    last_replayed_at    TIMESTAMP,
    last_error          TEXT,
    first_fetched_at    TIMESTAMP     NOT NULL DEFAULT NOW(),
    last_fetched_at     TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_ext_product_doc_shop_ext_id UNIQUE (shop_code, external_product_id)
);

CREATE INDEX IF NOT EXISTS idx_ext_product_doc_status_time
    ON external_product_document (shop_code, projection_status, last_fetched_at DESC);
CREATE INDEX IF NOT EXISTS idx_ext_product_doc_payload_gin
    ON external_product_document USING GIN (raw_payload jsonb_path_ops);

-- 3. 物流跟踪号回写台账（以 package_code 幂等，支持两步断点续传）
CREATE TABLE IF NOT EXISTS fulfillment_writeback_record (
    id                      BIGSERIAL PRIMARY KEY,
    package_code            VARCHAR(64)   NOT NULL,
    sales_order_code        VARCHAR(128)  NOT NULL,
    platform_order_no       VARCHAR(128)  NOT NULL,
    fulfillment_order_code  VARCHAR(64)   NOT NULL,
    shipment_code           VARCHAR(64)   NOT NULL,
    channel_code            VARCHAR(64)   NOT NULL,
    tracking_no             VARCHAR(128)  NOT NULL,
    shop_code               VARCHAR(64)   NOT NULL,
    sales_platform          VARCHAR(32)   NOT NULL,
    status                  VARCHAR(32)   NOT NULL,
    adapter_name            VARCHAR(64)   NOT NULL,
    external_fulfillment_id VARCHAR(128),
    external_shipment_id    VARCHAR(128),
    retry_count             INT           NOT NULL DEFAULT 0,
    last_error              TEXT,
    last_attempted_at       TIMESTAMP,
    created_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_fulfillment_wb_package_code UNIQUE (package_code)
);

CREATE INDEX IF NOT EXISTS idx_fulfillment_wb_status
    ON fulfillment_writeback_record (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_fulfillment_wb_sales_order
    ON fulfillment_writeback_record (sales_order_code);

-- 4. 取消订单回写台账（以 sales_order_code 幂等）
CREATE TABLE IF NOT EXISTS order_cancel_writeback_record (
    id                BIGSERIAL PRIMARY KEY,
    sales_order_code  VARCHAR(128)  NOT NULL,
    platform_order_no VARCHAR(128)  NOT NULL,
    shop_code         VARCHAR(64)   NOT NULL,
    sales_platform    VARCHAR(32)   NOT NULL,
    reason            VARCHAR(512),
    status            VARCHAR(32)   NOT NULL,
    adapter_name      VARCHAR(64)   NOT NULL,
    retry_count       INT           NOT NULL DEFAULT 0,
    last_error        TEXT,
    last_attempted_at TIMESTAMP,
    created_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_order_cancel_wb_sales_order_code UNIQUE (sales_order_code)
);

CREATE INDEX IF NOT EXISTS idx_order_cancel_wb_status
    ON order_cancel_writeback_record (status, updated_at DESC);

-- 5. 本地商品刊登镜像表（消费 GoodsListingChanged 维护，彻底替代 goods-client Feign）
CREATE TABLE IF NOT EXISTS local_goods_listing (
    id               BIGSERIAL PRIMARY KEY,
    shop_code        VARCHAR(64)   NOT NULL,
    platform_sku     VARCHAR(128)  NOT NULL,
    sales_platform   VARCHAR(32)   NOT NULL,
    related_sku_code VARCHAR(128),
    sales_status     VARCHAR(32)   NOT NULL,
    updated_at       TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_local_goods_listing_shop_sku UNIQUE (shop_code, platform_sku)
);

CREATE INDEX IF NOT EXISTS idx_local_goods_listing_status
    ON local_goods_listing (sales_status, shop_code);
```

### 7.2 Outbox、DLT 归档与可观测性

- **`waves-order-sync`（`sync-app/src/main/resources/application-db.properties`）**：
  - 新增 `waves.eventing.outbox.enabled=true`
  - 扩展 `waves.eventing.dlt.archive.topics=SellableInventoryReportRequested-dlt,SalesPackageHandedOver-dlt,SalesOrderCancelled-dlt,GoodsListingChanged-dlt`
- **`waves-goods`（`application-db.properties`）**：
  - 开启 `waves.eventing.consumer.enabled=true`
  - 开启 `waves.eventing.dlt.archive.enabled=true`
  - 新增 `waves.eventing.dlt.archive.topics=PlatformProductSynced-dlt`
- **前端 `/ops/events` 静态清单**：同步在 `waves-frontend/src/lib/schemas/ops.ts` 中将 `waves-order-sync` 纳入 `OUTBOX_OPS_SERVICES`、将 `waves-goods` 纳入 `DLT_OPS_SERVICES` 并补齐对应 Topic（直至阶段 4 改为动态查询）。
- **Micrometer 指标（接入既有 Prometheus / Grafana）**：
  - `waves_channel_product_sync_total{platform, shop, status}`
  - `waves_channel_doc_replay_total{doc_type, platform, status}`
  - `waves_channel_tracking_push_total{platform, status}` / `waves_channel_tracking_push_duration`
  - `waves_channel_order_cancel_push_total{platform, status}`

---

## 8. REST API 契约、权限与前端工作台（`/orders/sync`）

### 8.1 REST API 清单（全部复用现有网关 `/api/sync/**` 路由）

既有接口 `/api/sync/trigger`、`/api/sync/status`、`/api/sync/inventory-reports/**`、`/api/sync/mock/**` 保持 100% 向后兼容。新增接口如下：

| 方法与路径 | 权限 | 说明 |
|---|---|---|
| `GET /api/sync/capabilities` | `sync:status:read` | 返回各平台/店铺 5 项能力（拉商品/拉订单/推跟踪号/推库存/推取消单）的启用状态与适配器摘要 |
| `POST /api/sync/products/trigger` | `sync:trigger:write` | 手动触发一次外部商品增量拉取（同步留存原始文档并投影发事件） |
| `GET /api/sync/external-orders` | `sync:document:read` | 分页查询外部原始订单文档（支持 `shopCode`、`salesPlatform`、`projectionStatus`、`externalOrderId`、时间范围） |
| `GET /api/sync/external-orders/{id}` | `sync:document:read` | 查看原始订单详情与完整格式化 JSON 报文、映射结果及重放历史 |
| `POST /api/sync/external-orders/{id}/replay` | `sync:replay:write` | 单条重放原始订单（支持 `forceReplay=true`） |
| `POST /api/sync/external-orders/replay` | `sync:replay:write` | 按条件批量重放外部原始订单（返回命中数/成功数/跳过数/失败数） |
| `GET /api/sync/external-products` | `sync:document:read` | 分页查询外部原始商品文档 |
| `GET /api/sync/external-products/{id}` | `sync:document:read` | 查看原始商品详情与完整 JSON 报文 |
| `POST /api/sync/external-products/{id}/replay` | `sync:replay:write` | 单条重放原始商品 |
| `POST /api/sync/external-products/replay` | `sync:replay:write` | 按条件批量重放外部原始商品 |
| `GET /api/sync/fulfillment-writebacks` | `sync:writeback:read` | 分页查询物流跟踪号回写台账（按 `shopCode`、`status`、`packageCode`、`salesOrderCode` 筛选） |
| `POST /api/sync/fulfillment-writebacks/{packageCode}/retry` | `sync:writeback:write` | 手动重试失败或卡在 `FULFILLMENT_CREATED` 的物流跟踪号回写 |
| `GET /api/sync/order-cancels` | `sync:writeback:read` | 分页查询取消订单回写台账 |
| `POST /api/sync/order-cancels/{salesOrderCode}/retry` | `sync:writeback:write` | 手动重试失败的取消订单回写 |

### 8.2 前端工作台升级（`waves-frontend/src/routes/_authed/orders/sync/`）

将 `/orders/sync` 升级为 **5 Tab B2 渠道集成工作台**：

1. **订单同步与原始文档**：顶部能力状态条 + 触发按钮 + `external_order_document` 列表 + 右侧抽屉 **JSON 原始报文预览** + 单条/勾选批量「重放至 ERP」按钮。
2. **商品同步与原始文档**：手动触发商品拉取 + `external_product_document` 列表 + JSON 预览 + 重放按钮。
3. **可售库存上报**（复用既有 Tab）：状态水位与上报流水。
4. **物流跟踪号回写**：展示 Waves 订单号、Medusa 订单号、包裹号、运单号、外部 Fulfillment ID、状态与错误信息 + 失败单「重试」按钮。
5. **取消订单回写**：展示取消原因、目标平台状态与重试操作。

所有新增响应 Zod Schema 使用 `.strict()`，并补充 Node-only Vitest 单元测试。

### 8.3 Compose 环境变量扩展（`deploy/docker-compose.medusa-sync.yml`）

```yaml
services:
  waves-order-sync:
    environment:
      WAVES_SYNC_MOCK_ENABLED: "false"
      WAVES_SYNC_MEDUSA_ENABLED: "true"
      WAVES_SYNC_MEDUSA_BASE_URL: "${WAVES_SYNC_MEDUSA_BASE_URL:-http://host.docker.internal:9000}"
      WAVES_SYNC_MEDUSA_API_KEY: "${MEDUSA_SECRET_API_KEY:?MEDUSA_SECRET_API_KEY is required}"
      WAVES_SYNC_MEDUSA_SHOP_CODE: "${WAVES_SYNC_MEDUSA_SHOP_CODE:-MEDUSA}"
      WAVES_SYNC_MEDUSA_PRODUCT_SYNC_ENABLED: "${WAVES_SYNC_MEDUSA_PRODUCT_SYNC_ENABLED:-true}"
      WAVES_SYNC_MEDUSA_INVENTORY_REPORT_ENABLED: "${WAVES_SYNC_MEDUSA_INVENTORY_REPORT_ENABLED:-true}"
      WAVES_SYNC_MEDUSA_INVENTORY_MODE: "${WAVES_SYNC_MEDUSA_INVENTORY_MODE:-DIRECT_STOCKED}"
      WAVES_SYNC_MEDUSA_LOCATION_ID: "${WAVES_SYNC_MEDUSA_LOCATION_ID:-}"
      WAVES_SYNC_MEDUSA_TRACKING_PUSH_ENABLED: "${WAVES_SYNC_MEDUSA_TRACKING_PUSH_ENABLED:-true}"
      WAVES_SYNC_MEDUSA_TRACKING_URL_TEMPLATE: "${WAVES_SYNC_MEDUSA_TRACKING_URL_TEMPLATE:-}"
      WAVES_SYNC_MEDUSA_CANCEL_PUSH_ENABLED: "${WAVES_SYNC_MEDUSA_CANCEL_PUSH_ENABLED:-true}"
    extra_hosts:
      - "host.docker.internal:host-gateway"
```

---

## 9. 分步实施拆单计划（5 步 PR）与验收出口标准

### 9.1 拆单计划

| 步骤 | 范围 | 涉及模块 | 验收标准 |
|---|---|---|---|
| **Step 1** | **多模块重构 + 去 Feign 化 + 开启 Outbox**：拆分 `sync-spi` / `sync-platform-medusa` / `sync-platform-mock` / `sync-platform-amazon` / `sync-app`；更新 `.github/scripts/affected-modules.py`、`.ci/pom.xml`、`Dockerfile` / `Dockerfile.native`；开启 `waves-order-sync` Transactional Outbox；新增 `local_goods_listing` 并消费 `GoodsListingChanged`，移除 `waves-goods-client` 依赖 | `waves-order-sync/*`、`.github/scripts/affected-modules.py`、`.ci/pom.xml`、`db/migration/waves-order-sync/` | 全子模块单测 + JaCoCo 达标；`waves-order-sync` 依赖树零 `clients/*`；JVM 与 Native 镜像构建通过且既存 E2E/Demo 不回归 |
| **Step 2** | **PG `JSONB` 原始文档留存/重放底座 + 获取商品闭环**：落地 `external_order_document` / `external_product_document`（`JSONB` + GIN 索引）与单条/批量 Replay API；改造 `MedusaOrderPuller` 接入 Raw Staging + Replay；新增 `PlatformProductSynced`、`MedusaProductPuller` 与 `waves-goods` 幂等 Upsert Consumer + `PlatformProductSynced-dlt` | `waves-common`、`waves-order-sync/*`、`waves-goods`、`db/migration/waves-order-sync/`、`db/migration/waves-goods/` | `db-smoke` 校验 `JSONB` 列与 GIN 索引通过；实机拉取 Medusa 商品与订单后 PG 原文完整可见；修改映射/补建 SKU 后通过 Replay API 成功离线重放至 ERP |
| **Step 3** | **可售库存回传闭环**：`PlatformInventoryPusher` 升级为 `(salesPlatform, shopCode)` 双维度路由；实现 `MedusaInventoryPusher`（自动发现 Stock Location、`sku -> inventory_item_id` 精确映射与缓存、`DIRECT_STOCKED` 防超卖策略）；更新 `deploy/docker-compose.medusa-sync.yml` | `waves-order-sync/*`、`deploy/` | 单测覆盖 `WAVESSHOP` 与 `MEDUSA` 路由隔离、SKU 不存在降级 `FAILED`、5xx 上抛重试；实机调整 Waves 库存后 Medusa Admin 库存即时同步更新 |
| **Step 4** | **物流跟踪号回写 + 取消订单回写闭环**：`waves-common` 新增 `SalesPackageHandedOver` / `SalesOrderCancelled`；`waves-order` 在 `PackageService.handover` 与 `SalesOrderService.cancel` 经 Outbox 发布；`V3` 落地 `fulfillment_writeback_record` 与 `order_cancel_writeback_record`；实现 `MedusaTrackingPusher`（两步协议 + 双重幂等）与 `MedusaOrderCancelPusher`；补齐查询与重试 REST API 及 Native Hints | `waves-common`、`waves-order`、`waves-order-sync/*`、`db/migration/waves-order-sync/` | 单测覆盖两步断点续传不重复建 Fulfillment、取消幂等与防回环；实机包裹交接后 Medusa Storefront 实时渲染 `Tracking` 运单号；实机取消未发货单后 Medusa 订单同步取消 |
| **Step 5** | **前端 5-Tab 渠道集成台 + 全链路实机验收 + 文档收口**：升级 `/orders/sync`（含 JSON 原始文档预览抽屉、重放与回写重试）、更新 `/ops/events` 静态清单、补齐 Zod `.strict()` 与 Vitest 单测；提供可选联调引导脚本；执行 Medusa 全链路实机验收并刷新 `docs/roadmap.md` 与 `deploy/medusa/README.md` | `waves-frontend`、`deploy/medusa/`、`docs/`、`scripts/`（可选） | 前端 `typecheck/lint/test/build` 全绿；端到端 5 大能力一次跑通且零 DLT 死信残留 |

### 9.2 出口验收清单

- [ ] `waves-order-sync` 下 5 个子模块边界清晰，`sync-platform-*` 零 Waves 业务 / JPA / Kafka / Feign 依赖；`sync-app` 彻底移除 `waves-goods-client`。
- [ ] PostgreSQL 16 `external_order_document` 与 `external_product_document` 正确落盘完整原始 JSON（`JSONB` + GIN 索引），且支持单条/批量条件重放（`replay_count` 递增、下游幂等不重复建单）。
- [ ] Medusa v2 源码零修改，通过原生 Admin API 跑通 **5 大能力闭环**：拉取商品 → 关联 SKU 上架 → 外部下单拉单 → 可售库存回传扣减 → 履约交接回写运单号（Storefront 实时显示 `Tracking`）+ 未发货单取消同步。
- [ ] `WAVESSHOP` 与 `MEDUSA` 同属 `SalesPlatform.INDEPENDENT`，库存上报 / 物流回写 / 取消单路由严格隔离、互不串台。
- [ ] GraalVM CE 25 Native Image 构建与启动通过，零 `MissingReflectionRegistrationError` / `unsupported protocol` 报错；全子模块 JaCoCo 门禁达标。
- [ ] 全链路验收后 `waves_order_sync`、`waves_order`、`waves_goods` 均无未预期 DLT 死信残留。

---

## 10. 边界与暂缓事项

- **暂不纳入本期（按需二期推进）**：
  - 运单签收（`delivered`）状态回写 Medusa（`mark-as-delivered`）。
  - 售后退款 / 退货逆向双向同步。
  - 商品标题、价格、类目从 ERP 反向推送至外部平台。
  - 外部原始文档冷热归档 / 按月分区（初期 PostgreSQL `JSONB` 单表足够支撑百万级文档；后续体量增长再按 `created_at` 做声明式分区或归档至对象存储）。
- **新平台扩展范式**：后续接入 Shopify、Amazon SP-API、eBay 或自研商城时，仅需在 `waves-order-sync/` 下新增 `sync-platform-<name>` 子模块并按需实现 `sync-spi` 中的 1–5 个接口，在 `sync-app` 注册依赖并补齐配置项即可，Waves ERP 核心业务域零改动。
