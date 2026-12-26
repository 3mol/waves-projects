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
7. **未匹配商品订单异常态自愈（替代直接进 DLT）**：`waves-order` 消费 `PlatformOrderReceived` 发现有未匹配/未上架/未绑定内部 SKU 的 `platformSku` 时，不直接抛错落入 DLT 导致运营看不到订单，而是落盘为 `ABNORMAL`（`SKU_UNMATCHED`）并经 Outbox 发布 **`SalesOrderSkuMissing`**；`waves-order-sync` 按 `(shopCode, platformSku)` 冷却防抖后按需补拉该商品；后续无论自动补拉上架还是运营手工绑定上架，**直接复用既有 `GoodsListingChanged` 事件**自动回填并批量解锁异常订单转正为 `PENDING`。
8. **商品同步阶段持久化库存上报元数据（热路径零额外 HTTP GET）**：拉取商品时一并展开并持久化第三方库存标识（如 Medusa `inventory_item_id`、`location_id`，Shopify 同理）至 `external_product_sku_index.inventory_sync_meta (JSONB)`；上报可售库存热路径直接 O(1) 读取本地元数据进行单次 POST 直推，仅在本地缺失或远端返回 `404` 时回源 GET 自愈并回写索引。

### 1.3 端到端架构总图

```mermaid
flowchart TB
    subgraph External["外部第三方平台"]
        direction LR
        MED["Medusa v2 商城<br/>Admin :9000 / Storefront :8000"]
        AMZ["Amazon SP-API<br/>（占位模块）"]
        MOCK["Mock 平台<br/>（联调 / Demo / E2E）"]
    end

    subgraph Hub["waves-order-sync（宿主机 :8090 / 容器 :8080 · 渠道集成中枢）"]
        direction TB
        subgraph Adapters["平台插件层（仅依赖 sync-spi）"]
            direction LR
            PM["sync-platform-medusa"]
            PA["sync-platform-amazon"]
            PK["sync-platform-mock"]
        end

        SPI["sync-spi 契约层<br/>5 大 SPI 接口 · Raw 文档 · Mapper · 异常分层"]

        subgraph Runtime["宿主运行时层"]
            direction LR
            APP["sync-app<br/>调度 · 重放引擎 · REST 管理台 · Outbox/DLT"]
            PG[("PostgreSQL 16<br/>waves_order_sync<br/>JSONB 文档 + SKU 索引<br/>游标 · 回写台账 · 镜像")]
        end

        PM --> SPI
        PA --> SPI
        PK --> SPI
        APP --> SPI
        APP <--> PG
    end

    subgraph Kafka["Kafka 事件总线（100% 异步解耦 · 零 Feign）"]
        direction LR
        K_IN["入站拉取总线<br/>PlatformProductSynced<br/>PlatformOrderReceived"]
        K_OUT["出站回传总线<br/>SellableInventoryReportRequested<br/>SalesPackageHandedOver<br/>SalesOrderCancelled"]
        K_HEAL["协同与自愈总线<br/>SalesOrderSkuMissing<br/>GoodsListingChanged"]
    end

    subgraph ERP["Waves ERP 核心业务域"]
        direction LR
        G["waves-goods :8081<br/>商品中心（Outbox + DLT）"]
        O["waves-order :8082<br/>销售订单（Outbox + DLT + ABNORMAL）"]
        I["waves-inventory :8086<br/>库存中心（Outbox + DLT）"]
    end

    MED <--> PM
    AMZ <--> PA
    MOCK <--> PK

    APP -->|"① 拉取商品 / ② 拉取订单"| K_IN
    K_IN --> G
    K_IN --> O

    I -->|"③ 可售库存"| K_OUT
    O -->|"④ 物流跟踪号 / ⑤ 取消单"| K_OUT
    K_OUT --> APP

    O -.->|"缺 SKU 补拉"| K_HEAL
    G -.->|"刊登镜像 / 异常单解锁"| K_HEAL
    K_HEAL -.-> APP
    K_HEAL -.-> O

    classDef ext fill:#f1f5f9,stroke:#64748b,color:#0f172a
    classDef adapter fill:#dbeafe,stroke:#2563eb,color:#0f172a
    classDef spi fill:#e0e7ff,stroke:#4f46e5,color:#0f172a
    classDef app fill:#dcfce7,stroke:#16a34a,color:#0f172a
    classDef db fill:#fef3c7,stroke:#d97706,color:#0f172a
    classDef bus fill:#fae8ff,stroke:#a21caf,color:#0f172a
    classDef erp fill:#ffe4e6,stroke:#e11d48,color:#0f172a

    class MED,AMZ,MOCK ext
    class PM,PA,PK adapter
    class SPI spi
    class APP app
    class PG db
    class K_IN,K_OUT,K_HEAL bus
    class G,O,I erp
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
flowchart TB
    APP["sync-app（唯一可运行入口 · 无 clients/* 依赖）"]

    subgraph Adapters["平台适配器（零 ERP / JPA / Kafka 依赖）"]
        direction LR
        MED["sync-platform-medusa"]
        MOCK["sync-platform-mock"]
        AMZ["sync-platform-amazon"]
    end

    subgraph Infra["Waves 基础设施"]
        direction LR
        COMMON["waves-common"]
        EVENT["waves-eventing"]
        LOG["waves-logging-starter"]
    end

    SPI["sync-spi（纯抽象接口与规范模型）"]

    APP --> MED
    APP --> MOCK
    APP --> AMZ
    APP --> COMMON
    APP --> EVENT
    APP --> LOG

    MED --> SPI
    MOCK --> SPI
    AMZ --> SPI

    classDef app fill:#dcfce7,stroke:#16a34a,color:#0f172a
    classDef adapter fill:#dbeafe,stroke:#2563eb,color:#0f172a
    classDef infra fill:#f1f5f9,stroke:#64748b,color:#0f172a
    classDef spi fill:#e0e7ff,stroke:#4f46e5,color:#0f172a

    class APP app
    class MED,MOCK,AMZ adapter
    class COMMON,EVENT,LOG infra
    class SPI spi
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

### 3.0 SPI 核心接口与异常体系类图

```mermaid
classDiagram
    direction TB

    class PlatformAdapterPort {
        <<interface>>
        +SalesPlatform platform
        +Boolean enabled
        +String adapterName
        +supports(platform, shopCode) Boolean
    }

    class PlatformProductPuller {
        <<interface>>
        +String shopCode
        +String adapterKey
        +pullProducts(cursor, limit) ProductPullBatch
        +pullProductsBySkus(skus) List~RawExternalProduct~
    }

    class ExternalProductDocumentMapper {
        <<interface>>
        +Int mapperVersion
        +map(shopCode, rawJson) List~ExternalProduct~
    }

    class PlatformOrderPuller {
        <<interface>>
        +String shopCode
        +String adapterKey
        +pullOrders(cursor, limit) OrderPullBatch
    }

    class ExternalOrderDocumentMapper {
        <<interface>>
        +Int mapperVersion
        +map(shopCode, rawJson) OrderMapResult
    }

    class PlatformTrackingPusher {
        <<interface>>
        +pushTracking(cmd) TrackingPushReceipt
    }

    class PlatformInventoryPusher {
        <<interface>>
        +pushInventory(cmd) InventoryPushReceipt
    }

    class PlatformOrderCancelPusher {
        <<interface>>
        +pushOrderCancel(cmd) OrderCancelPushReceipt
    }

    class PlatformIntegrationException {
        <<abstract>>
        +String adapterName
        +String detail
    }

    class PlatformRetryableException {
        +Int httpStatus
    }

    class PlatformPermanentException {
        +String errorCode
    }

    PlatformAdapterPort <|-- PlatformProductPuller
    PlatformAdapterPort <|-- ExternalProductDocumentMapper
    PlatformAdapterPort <|-- PlatformOrderPuller
    PlatformAdapterPort <|-- ExternalOrderDocumentMapper
    PlatformAdapterPort <|-- PlatformTrackingPusher
    PlatformAdapterPort <|-- PlatformInventoryPusher
    PlatformAdapterPort <|-- PlatformOrderCancelPusher

    PlatformIntegrationException <|-- PlatformRetryableException
    PlatformIntegrationException <|-- PlatformPermanentException
```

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

    /**
     * 按 platformSku 按需定向补拉（供消费 SalesOrderSkuMissing 时触发）。
     * 默认返回空列表，不支持按 SKU 反查的平台可忽略。
     */
    fun pullProductsBySkus(skus: Set<String>): List<RawExternalProduct> = emptyList()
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
    /** 供库存上报热路径直推使用的第三方元数据（持久化到 external_product_sku_index.inventory_sync_meta JSONB），如 inventory_item_id / location_id */
    val externalInventoryMetaJson: String = "{}",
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
    /** 来自本地 external_product_sku_index.inventory_sync_meta (JSONB)，热路径免除额外 HTTP GET */
    val externalInventoryMetaJson: String? = null,
)

data class InventoryPushReceipt(
    val adapterName: String,
    val externalRequestId: String,
    val message: String,
    /** 冷路径回源自愈后返回最新元数据 JSON，供 sync-app 回写更新 external_product_sku_index */
    val refreshedInventoryMetaJson: String? = null,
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
    subgraph Online["在线拉取路径（Stage 1 + Stage 2）"]
        direction LR
        API["第三方 Admin API"] --> PULL["Platform*Puller<br/>拉取 Raw JSON"]
        subgraph PG_TX["PostgreSQL 本地事务（waves_order_sync 原子提交）"]
            direction LR
            DOC["1. Upsert 原始文档 JSONB<br/>计算 SHA-256 + SKU 索引"] --> CUR["2. 推进游标<br/>order_sync_cursor"] --> MAP["3. 纯函数 Mapper<br/>解析规范模型"] --> OUT["4. 写入 outbox_event"]
        end
        PULL --> DOC
    end

    subgraph Replay["离线重放路径（字段扩展 / 修复 Mapper / 补建 SKU 后）"]
        direction LR
        RAPI["Replay API<br/>单条 / 条件批量"] --> READ["重读本地 JSONB 原文"] --> RMAP["最新 Mapper 重解析"] --> ROUT["写 outbox_event<br/>replay_count++"]
    end

    OUT -->|"afterCommit"| K["Kafka"]
    ROUT -->|"afterCommit"| K
    K --> ERP["waves-order / waves-goods"]

    classDef ext fill:#f1f5f9,stroke:#64748b,color:#0f172a
    classDef step fill:#dbeafe,stroke:#2563eb,color:#0f172a
    classDef replay fill:#fef3c7,stroke:#d97706,color:#0f172a
    classDef bus fill:#fae8ff,stroke:#a21caf,color:#0f172a
    classDef erp fill:#ffe4e6,stroke:#e11d48,color:#0f172a

    class API ext
    class PULL,DOC,CUR,MAP,OUT step
    class RAPI,READ,RMAP,ROUT replay
    class K bus
    class ERP erp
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

### 4.5 库存上报元数据派生索引（热路径零额外 HTTP GET）

为了在可售库存上报时避免每次都先调用第三方 `GET` 反查内部 ID（节省 API 配额、降低 `429` 限流风险且服务重启无需预热）：

- 商品同步落盘 `external_product_document.raw_payload (JSONB)` 的同时，纯函数 `ExternalProductDocumentMapper` 从原文提取每个 Variant SKU 的第三方库存标识（`externalInventoryMetaJson`），同事务 Upsert 至轻量索引表 **`external_product_sku_index`**（唯一键 `(shop_code, platform_sku)`，`inventory_sync_meta JSONB NOT NULL`）。
- **跨平台通用字段示例**：
  - Medusa v2：`{"inventory_item_id": "iitem_...", "location_id": "sloc_..."}`
  - Shopify：`{"inventory_item_id": "gid://shopify/InventoryItem/...", "location_id": "gid://shopify/Location/..."}`
  - Amazon / eBay：`{"listing_id": "...", "offer_id": "..."}`
- **热路径（99%）**：`InventoryReportService` 消费 `SellableInventoryReportRequested` → 按 `(shopCode, platformSku)` 直查本地 `external_product_sku_index` → 将 `inventory_sync_meta` 随 `PushInventoryCommand` 传入 → 适配器**单次 HTTP POST 直达更新库存**。
- **冷路径自愈（1%）**：本地无索引（如历史未同步商品）或远端重建 `inventory_item_id` 导致 POST 返回 `404` 时，适配器自动回源 GET 查询一次并随 `InventoryPushReceipt.refreshedInventoryMetaJson` 返回，`sync-app` 回写更新 `external_product_sku_index` 后完成重试。

---

## 5. 全链路 Kafka 事件契约与 ERP 侧接线（100% Kafka 解耦）

### 5.1 7 类事件完整矩阵

| # | 能力 | Kafka Topic | 消息 Key | Producer | Consumer | Outbox / DLT | 幂等键 |
|---|---|---|---|---|---|---|---|
| 1 | 获取商品 | `PlatformProductSynced`（**新增**） | `$shopCode:$platformSku` | `waves-order-sync` | `waves-goods` | Outbox + `PlatformProductSynced-dlt` | `(shopCode, platformSku)` |
| 2 | 获取订单 | `PlatformOrderReceived`（既有） | `platformOrderNo` | `waves-order-sync` | `waves-order` | Outbox + `PlatformOrderReceived-dlt` | `salesOrderCode` |
| 3 | 缺商品自动补拉 | `SalesOrderSkuMissing`（**新增**） | `$shopCode:$salesOrderCode` | `waves-order` | `waves-order-sync` | Outbox + `SalesOrderSkuMissing-dlt` | `(shopCode, platformSku)` 60s 冷却 |
| 4 | 上报物流跟踪号 | `SalesPackageHandedOver`（**新增**） | `salesOrderCode` | `waves-order` | `waves-order-sync` | Outbox + `SalesPackageHandedOver-dlt` | `packageCode` |
| 5 | 上报可售库存 | `SellableInventoryReportRequested`（既有） | `$shopCode:$platformSku` | `waves-inventory` | `waves-order-sync` | Outbox + `SellableInventoryReportRequested-dlt` | `reportRequestId` + `reportVersion` |
| 6 | 取消订单 | `SalesOrderCancelled`（**新增**） | `salesOrderCode` | `waves-order` | `waves-order-sync` | Outbox + `SalesOrderCancelled-dlt` | `salesOrderCode` |
| 7 | 刊登镜像与异常单解锁 | `GoodsListingChanged`（既有） | `relatedSkuCode ?: platformSku` | `waves-goods` | `waves-inventory` + `waves-order-sync`（**新增**）+ `waves-order`（**新增**） | Outbox + `GoodsListingChanged-dlt` | `(shopCode, platformSku)` |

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
4. **`SalesOrderSkuMissing`**：
   ```kotlin
   data class SalesOrderSkuMissingPayload(
       val salesOrderCode: String,
       val platformOrderNo: String,
       val salesPlatform: SalesPlatform,
       val shopCode: String,
       val missingPlatformSkus: List<String>,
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

#### D. 未匹配商品异常订单闭环（`ABNORMAL` + `SalesOrderSkuMissing` + 复用 `GoodsListingChanged`）

替代「找不到商品直接抛异常进 DLT 死信」的旧行为，避免已付款客户订单在订单列表隐身：

```mermaid
sequenceDiagram
    autonumber
    participant OS as waves-order-sync
    participant O as waves-order
    participant G as waves-goods
    participant OP as 运营人员

    OS->>O: PlatformOrderReceived（含未匹配 platformSku）
    Note over O: 落盘为 ABNORMAL（SKU_UNMATCHED）<br/>禁止确认与履约，允许取消同步
    O->>OS: Outbox: SalesOrderSkuMissing
    Note over OS: 按 (shopCode, sku) 60s 冷却防抖<br/>按需调用 pullProductsBySkus
    OS->>G: PlatformProductSynced（含库存元数据已存 PG）

    alt 内部已存在同码 SKU 且开启 auto-bind-sku
        G->>O: GoodsListingChanged（ON_SALE + relatedSkuCode）
    else 尚未建立内部 SKU
        Note over G: 落为 DRAFT（待关联 SKU）
        OP->>G: 关联产品 SKU 并上架
        G->>O: GoodsListingChanged（ON_SALE + relatedSkuCode）
    end

    Note over O: 批量回填 ABNORMAL 单的 productSku<br/>整单补齐后自动转正为 PENDING（可确认/履约）
```

- **状态与约束（`waves-common` + `waves-order`）**：
  - `SalesOrderStatus` 新增 **`ABNORMAL`**；新增 `SalesOrderAbnormalReason`（首发 `SKU_UNMATCHED`）及 `SalesOrder.abnormalReason` / `abnormalDetail` 字段（`SalesOrderItem.productSku` 允许为空串表示待匹配）。
  - `ABNORMAL` 订单**禁止**确认（`confirm`）与创建履约单，但**允许**取消（取消时同样发 `SalesOrderCancelled` 同步取消外部单）。
  - 多 SKU 订单逐项匹配：消费 `GoodsListingChanged`（过滤 `salesStatus == ON_SALE && !relatedSkuCode.isNullOrBlank()`）时，批量查询本店处于 `ABNORMAL` 且含该 `platformSku` 的订单并回填 `productSku`；仅当整张订单所有明细行均补齐时，才自动清除异常标记并流转为 `PENDING`。
  - **额外红利**：直接复用既有 `GoodsListingChanged`（无需新增《商品已同步》事件），同时自动覆盖「按需补拉后自动绑定上架」与「商品落 `DRAFT` 后运营手工关联 SKU 上架」两条解锁路径。
- **防限流风暴（`waves-order-sync`）**：消费 `SalesOrderSkuMissing` 时，按 `(shopCode, platformSku)` 维护 **冷却去重窗口（默认 60s）**，避免爆款商品短时间涌入数百单打爆第三方 API `429`。补拉结果照常走 `external_product_document (JSONB)` + `external_product_sku_index` + `PlatformProductSynced` 链路。
- **人工兜底接口**：`waves-order` 新增 `POST /api/sales-orders/{code}/retry-match`（及异常单列表筛选），供运营排查或手动刷新。
- **下游兼容**：`waves-stats` 与前端 `SalesOrderStatus` 枚举同步适配 `ABNORMAL`（异常单单列计数，不误计为已完成或已履约）。

---

## 6. Medusa v2 平台模块（`sync-platform-medusa`）完整实现映射

> **零修改 Medusa 源码**：全部 5 项能力均调用 Medusa v2.25.5 原生 Admin REST API（Secret API Key Basic Auth），直接复用现有 `ghcr.io/3mol/medusa-dtc-starter:latest` 镜像（Storefront 已支持实时展示 `fulfillments.labels[].tracking_number`）。

### 6.0 模块实现与依赖倒置类图

```mermaid
classDiagram
    direction LR

    class PlatformProductPuller {
        <<interface>>
    }
    class ExternalProductDocumentMapper {
        <<interface>>
    }
    class PlatformOrderPuller {
        <<interface>>
    }
    class ExternalOrderDocumentMapper {
        <<interface>>
    }
    class PlatformTrackingPusher {
        <<interface>>
    }
    class PlatformInventoryPusher {
        <<interface>>
    }
    class PlatformOrderCancelPusher {
        <<interface>>
    }

    class MedusaProductPuller {
        +pullProducts(cursor, limit) ProductPullBatch
        +pullProductsBySkus(skus) List~RawExternalProduct~
    }
    class MedusaProductDocumentMapper {
        +map(shopCode, rawJson) List~ExternalProduct~
    }
    class MedusaOrderPuller {
        +pullOrders(cursor, limit) OrderPullBatch
    }
    class MedusaOrderDocumentMapper {
        +map(shopCode, rawJson) OrderMapResult
    }
    class MedusaTrackingPusher {
        +pushTracking(cmd) TrackingPushReceipt
    }
    class MedusaInventoryPusher {
        +pushInventory(cmd) InventoryPushReceipt
    }
    class MedusaOrderCancelPusher {
        +pushOrderCancel(cmd) OrderCancelPushReceipt
    }

    class MedusaAdminClient {
        <<interface>>
        +listProductsRaw(since, limit, offset) String
        +listOrdersRaw(since, limit, offset) String
        +getOrder(orderId) MedusaOrderDetail
        +createFulfillment(orderId, req) MedusaFulfillment
        +createShipment(orderId, fulId, req) MedusaShipment
        +listStockLocations() List~MedusaStockLocation~
        +findInventoryItemBySku(sku) MedusaInventoryItem
        +upsertInventoryLevel(itemId, locId, qty) void
        +cancelOrder(orderId) void
    }

    class RestClientMedusaAdminClient {
        -RestClient restClient
        -MedusaSyncProperties props
    }

    class MedusaSyncProperties {
        +Boolean enabled
        +String baseUrl
        +String shopCode
        +String inventoryMode
        +String locationId
    }

    PlatformProductPuller <|.. MedusaProductPuller
    ExternalProductDocumentMapper <|.. MedusaProductDocumentMapper
    PlatformOrderPuller <|.. MedusaOrderPuller
    ExternalOrderDocumentMapper <|.. MedusaOrderDocumentMapper
    PlatformTrackingPusher <|.. MedusaTrackingPusher
    PlatformInventoryPusher <|.. MedusaInventoryPusher
    PlatformOrderCancelPusher <|.. MedusaOrderCancelPusher

    MedusaProductPuller --> MedusaAdminClient
    MedusaOrderPuller --> MedusaAdminClient
    MedusaTrackingPusher --> MedusaAdminClient
    MedusaInventoryPusher --> MedusaAdminClient
    MedusaOrderCancelPusher --> MedusaAdminClient

    MedusaAdminClient <|.. RestClientMedusaAdminClient
    RestClientMedusaAdminClient --> MedusaSyncProperties
```

| 能力 | SPI 接口实现 | Medusa v2 Admin REST API | 关键实现与幂等策略 |
|---|---|---|---|
| **① 获取商品** | `MedusaProductPuller` + `MedusaProductDocumentMapper` | `GET /admin/products?fields=id,title,status,updated_at,*variants,*variants.prices,*variants.inventory_items,*variants.inventory_items.inventory,*variants.inventory_items.inventory.location_levels&order=updated_at&updated_at[gte]=...&limit=...&offset=...` | 按 `updated_at` 增量拉取（同时支持 `pullProductsBySkus` 按需补拉）；原始 JSON 存 `external_product_document`，同时提取 `inventory_item_id` 与 `location_id` 写入 `external_product_sku_index.inventory_sync_meta (JSONB)`；独立游标 `medusa:products:<shopCode>` |
| **② 获取订单** | `MedusaOrderPuller` + `MedusaOrderDocumentMapper` | `GET /admin/orders?fields=id,display_id,status,payment_status,currency_code,created_at,updated_at,*items&order=created_at&created_at[gte]=...&limit=...&offset=...` | 迁移 PR #131 实现；原文全量存 `external_order_document`（`JSONB`）；取消态或非允许支付态（默认 `authorized`/`captured`/`partially_captured`）记 `SKIPPED` 但原文不丢；独立游标 `medusa:orders:<shopCode>` |
| **③ 上报物流跟踪号** | `MedusaTrackingPusher` | ① `GET /admin/orders/{id}?fields=id,status,fulfillment_status,*items,*fulfillments,*fulfillments.items,*fulfillments.labels`<br/>② `POST /admin/orders/{id}/fulfillments`<br/>③ `POST /admin/orders/{id}/fulfillments/{ful_id}/shipments` | **两步协议 + 双重幂等**：创建 Fulfillment 时写入 `metadata: { waves_package_code, waves_shipment_code, waves_sales_order_code }`；Shipment 步骤写入 `labels: [{ tracking_number, tracking_url?, label_url: "" }]`。重放/超时恢复时优先复用本地 `external_fulfillment_id` 或反查远端 `metadata.waves_package_code`，**绝不重复创建 Fulfillment**；已含同 `tracking_number` 且 `shipped_at != null` 时直接幂等返回 `SHIPPED` |
| **④ 上报可售库存** | `MedusaInventoryPusher` | **热路径（单次 POST）**：`POST /admin/inventory-items/{id}/location-levels/{loc_id}`（无 level 则 `POST .../location-levels`）<br/>**冷路径自愈**：`GET /admin/stock-locations` + `GET /admin/inventory-items?sku={platformSku}` | 直接使用本地 `external_product_sku_index.inventory_sync_meta` 中的 `inventory_item_id` 与 `location_id` **零额外 GET 直推**；若本地缺失或 POST 返回 `404` 则回源 GET 一次并回写索引重试；SKU 在 Medusa 不存在抛 `PlatformPermanentException` |
| **⑤ 取消订单** | `MedusaOrderCancelPusher` | ① `GET /admin/orders/{id}?fields=id,status,fulfillment_status,*fulfillments`<br/>② `POST /admin/orders/{id}/cancel` | 若已为 `canceled`，幂等返回 `alreadyCancelled = true`；若已存在已发货 Fulfillment（`shipped_at != null`），抛 `PlatformPermanentException` 交由人工介入；否则执行取消 |

### 6.1 可售库存回传口径（`stocked_quantity` vs `reserved_quantity`）

Medusa 前台可售量 = `stocked_quantity - reserved_quantity`。通过配置项 `waves.sync.medusa.inventory-mode` 支持两种策略：

- **`DIRECT_STOCKED`（默认，防超卖优先）**：直接设置 `stocked_quantity = sellableQty`。订单被 Waves 拉走、尚未完成履约回写前，两端可售量会短暂偏保守；履约回写创建 Fulfillment 后 Medusa 自动释放 `reserved_quantity`，库存即时对齐。
- **`ALIGN_AVAILABLE`（可选）**：设置 `stocked_quantity = sellableQty + currentReservedQty`，使 Medusa 前台可售数与 Waves 上报值严格相等（需注意在订单未回写前的短暂窗口内存在超卖风险）。

---

## 7. 数据库 Schema（Flyway `V3`）、双 Profile 与 DLT/可观测设计

### 7.0 核心表 ER 关系图

```mermaid
erDiagram
    order_sync_cursor {
        bigint id PK
        varchar adapter_key UK
        varchar shop_code
        varchar cursor_timestamp
        varchar last_order_id
    }

    external_product_document {
        bigint id PK
        varchar shop_code UK
        varchar external_product_id UK
        jsonb raw_payload
        varchar payload_hash
        varchar projection_status
        int replay_count
    }

    external_product_sku_index {
        bigint id PK
        varchar shop_code UK
        varchar platform_sku UK
        bigint source_document_id FK
        varchar external_variant_id
        jsonb inventory_sync_meta
    }

    external_order_document {
        bigint id PK
        varchar shop_code UK
        varchar external_order_id UK
        jsonb raw_payload
        varchar payload_hash
        varchar projection_status
        varchar mapped_order_code
        int replay_count
    }

    local_goods_listing {
        bigint id PK
        varchar shop_code UK
        varchar platform_sku UK
        varchar related_sku_code
        varchar sales_status
    }

    inventory_report_state {
        bigint id PK
        varchar shop_code UK
        varchar platform_sku UK
        bigint last_applied_version
        int last_reported_qty
    }

    inventory_report_record {
        bigint id PK
        varchar report_request_id UK
        varchar shop_code
        varchar platform_sku
        bigint report_version
        varchar status
    }

    fulfillment_writeback_record {
        bigint id PK
        varchar package_code UK
        varchar sales_order_code
        varchar platform_order_no
        varchar tracking_no
        varchar external_fulfillment_id
        varchar status
    }

    order_cancel_writeback_record {
        bigint id PK
        varchar sales_order_code UK
        varchar platform_order_no
        varchar status
    }

    external_product_document ||--o{ external_product_sku_index : "派生 SKU 元数据"
    external_product_sku_index |o--o| inventory_report_state : "热路径直推元数据"
    inventory_report_state ||--o{ inventory_report_record : "上报流水"
    external_order_document |o--o{ fulfillment_writeback_record : "包裹回写"
    external_order_document |o--o| order_cancel_writeback_record : "取消回写"
```

### 7.1 `db/migration/waves-order-sync/V3__channel_hub_tables.sql`

复用既有 `V1`（`inventory_report_state` / `inventory_report_record`）与 `V2`（`order_sync_cursor`），新增 6 张表：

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

-- 6. 外部商品 SKU 级库存上报元数据索引（PostgreSQL JSONB，库存上报热路径免除额外 HTTP GET）
CREATE TABLE IF NOT EXISTS external_product_sku_index (
    id                   BIGSERIAL PRIMARY KEY,
    shop_code            VARCHAR(64)   NOT NULL,
    sales_platform       VARCHAR(32)   NOT NULL,
    platform_sku         VARCHAR(128)  NOT NULL,
    external_product_id  VARCHAR(128)  NOT NULL,
    external_variant_id  VARCHAR(128)  NOT NULL,
    inventory_sync_meta  JSONB         NOT NULL DEFAULT '{}'::jsonb,
    source_document_id   BIGINT,
    updated_at           TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_ext_product_sku_idx_shop_sku UNIQUE (shop_code, platform_sku)
);

CREATE INDEX IF NOT EXISTS idx_ext_product_sku_idx_meta_gin
    ON external_product_sku_index USING GIN (inventory_sync_meta jsonb_path_ops);
```

> **同步变更 `waves-order` 迁移**（实施 Step 2 时新增 `db/migration/waves-order/V2__sales_order_abnormal_status.sql`）：为 `sales_order` 增加 `abnormal_reason VARCHAR(64)`、`abnormal_detail TEXT` 及状态索引 `(shop_code, status)`，`sales_order_item.product_sku` 约定空串表示待匹配商品。

### 7.2 Outbox、DLT 归档与可观测性

- **`waves-order-sync`（`sync-app/src/main/resources/application-db.properties`）**：
  - 新增 `waves.eventing.outbox.enabled=true`
  - 扩展 `waves.eventing.dlt.archive.topics=SellableInventoryReportRequested-dlt,SalesPackageHandedOver-dlt,SalesOrderCancelled-dlt,GoodsListingChanged-dlt,SalesOrderSkuMissing-dlt`
- **`waves-order`（`application-db.properties`）**：
  - 扩展 `waves.eventing.dlt.archive.topics=PlatformOrderReceived-dlt,GoodsListingChanged-dlt`
- **`waves-goods`（`application-db.properties`）**：
  - 开启 `waves.eventing.consumer.enabled=true`
  - 开启 `waves.eventing.dlt.archive.enabled=true`
  - 新增 `waves.eventing.dlt.archive.topics=PlatformProductSynced-dlt`
- **前端 `/ops/events` 静态清单**：同步在 `waves-frontend/src/lib/schemas/ops.ts` 中将 `waves-order-sync` 纳入 `OUTBOX_OPS_SERVICES`、将 `waves-goods` 纳入 `DLT_OPS_SERVICES` 并补齐 `waves-order` / `waves-order-sync` 对应 Topic（直至阶段 4 改为动态查询）。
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
| `POST /api/sales-orders/{code}/retry-match`（`waves-order`） | `order:sales:write` | 手动触发 `ABNORMAL`（`SKU_UNMATCHED`）订单重新匹配商品并转正为 `PENDING` |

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
| **Step 2** | **PG `JSONB` 原始文档留存/重放底座 + 获取商品闭环 + 异常订单自动解锁**：落地 `external_order_document` / `external_product_document` / `external_product_sku_index`（`JSONB` + GIN 索引）与单条/批量 Replay API；改造 `MedusaOrderPuller` 接入 Raw Staging + Replay；新增 `PlatformProductSynced`、`MedusaProductPuller`（展开 `inventory_items` 持久化库存元数据）与 `waves-goods` 幂等 Upsert Consumer + `PlatformProductSynced-dlt`；`waves-order` 新增 `ABNORMAL` 状态、`SalesOrderSkuMissing` Outbox 与消费 `GoodsListingChanged` 自动解锁异常单 + `retry-match` 接口；`waves-order-sync` 消费 `SalesOrderSkuMissing` 加 60s 冷却防抖按需补拉 | `waves-common`、`waves-order-sync/*`、`waves-goods`、`waves-order`、`db/migration/*` | `db-smoke` 校验 `JSONB` 列与 GIN 索引通过；实机未同步商品的订单落 `ABNORMAL`（非 DLT）→ 自动补拉上架或人工绑 SKU 后自动转 `PENDING`；修改映射后经 Replay API 成功离线重放 |
| **Step 3** | **可售库存回传闭环（热路径直推）**：`PlatformInventoryPusher` 升级为 `(salesPlatform, shopCode)` 双维度路由；实现 `MedusaInventoryPusher`（热路径直读 `external_product_sku_index.inventory_sync_meta` 单次 POST 直达、缺失或 `404` 冷路径 GET 自愈回写、`DIRECT_STOCKED` 防超卖策略）；更新 `deploy/docker-compose.medusa-sync.yml` | `waves-order-sync/*`、`deploy/` | 单测覆盖 `WAVESSHOP` 与 `MEDUSA` 路由隔离、热路径零 GET、冷路径 `404` 自愈回写、SKU 不存在降级 `FAILED`、5xx 上抛重试；实机调整 Waves 库存后 Medusa Admin 库存即时同步更新 |
| **Step 4** | **物流跟踪号回写 + 取消订单回写闭环**：`waves-common` 新增 `SalesPackageHandedOver` / `SalesOrderCancelled`；`waves-order` 在 `PackageService.handover` 与 `SalesOrderService.cancel` 经 Outbox 发布；`V3` 落地 `fulfillment_writeback_record` 与 `order_cancel_writeback_record`；实现 `MedusaTrackingPusher`（两步协议 + 双重幂等）与 `MedusaOrderCancelPusher`；补齐查询与重试 REST API 及 Native Hints | `waves-common`、`waves-order`、`waves-order-sync/*`、`db/migration/waves-order-sync/` | 单测覆盖两步断点续传不重复建 Fulfillment、取消幂等与防回环；实机包裹交接后 Medusa Storefront 实时渲染 `Tracking` 运单号；实机取消未发货单后 Medusa 订单同步取消 |
| **Step 5** | **前端 5-Tab 渠道集成台 + 全链路实机验收 + 文档收口**：升级 `/orders/sync`（含 JSON 原始文档预览抽屉、重放与回写重试）、更新 `/ops/events` 静态清单、补齐 Zod `.strict()` 与 Vitest 单测；提供可选联调引导脚本；执行 Medusa 全链路实机验收并刷新 `docs/roadmap.md` 与 `deploy/medusa/README.md` | `waves-frontend`、`deploy/medusa/`、`docs/`、`scripts/`（可选） | 前端 `typecheck/lint/test/build` 全绿；端到端 5 大能力一次跑通且零 DLT 死信残留 |

### 9.2 出口验收清单

- [ ] `waves-order-sync` 下 5 个子模块边界清晰，`sync-platform-*` 零 Waves 业务 / JPA / Kafka / Feign 依赖；`sync-app` 彻底移除 `waves-goods-client`。
- [ ] PostgreSQL 16 `external_order_document` 与 `external_product_document` 正确落盘完整原始 JSON（`JSONB` + GIN 索引），且支持单条/批量条件重放（`replay_count` 递增、下游幂等不重复建单）。
- [ ] `external_product_sku_index` 在商品同步阶段持久化 `inventory_sync_meta (JSONB)`，可售库存上报热路径零额外 HTTP GET，且 `404` 冷路径可自动回源修复并回写索引。
- [ ] 未匹配商品的订单落盘为 `ABNORMAL`（禁止确认与履约），触发 `SalesOrderSkuMissing`（60s 冷却防抖）按需补拉；商品上架绑定 SKU 后通过 `GoodsListingChanged` 自动批量解锁转正为 `PENDING`。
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
