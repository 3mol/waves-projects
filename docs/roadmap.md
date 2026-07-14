# Waves 产品路线图

## 已完成

### 产品中心（waves-goods, port 8081）
- SPU / 单品SKU / 组合品SKU
- 分类、属性定义、属性组（required 在属性组中定义）
- 平台上架商品（Goods）：关联产品SKU、商品属性 + 平台属性
- 双属性体系：商品属性（三元组）、平台属性（ASIN/FNSKU等）
- API Gateway 路由

---

## 设计已完成

### 库存中心（waves-inventory, port 8086）
- 仓库管理（自有仓/第三方仓/海外仓/退货仓）
- SKU 库存：可用库存 / 待发库存 / 不可用库存（三量模型）
- 入库单 / 出库单（PROCESSING → CONFIRMED / CANCELLED）
- 库存流水（不可变，含变更前后余额）
- 出库单驱动库存变动：SALES_ORDER 类型创建即锁定，确认扣减，取消释放
- 错误码 5001-5010

### 采购模块（waves-purchase, port 8085）
- 供应商管理
- 采购单（DRAFT → SUBMITTED → CONFIRMED → SHIPPED → PARTIAL_RECEIVED → FULLY_RECEIVED → CLOSED）
- 采购发运（SHIPPED 状态，在途由采购单追踪）
- 收货单（支持多采购单，指定仓库，确认时自动创建并确认入库单）
- 采购退货
- 成本分析（按供应商 / 按 SKU / 总览）
- 错误码 4001-4010

### 订单模块（waves-order, port 8082）
- 销售订单（PENDING → CONFIRMED → FULFILLING → SHIPPED → COMPLETED / CANCELLED）
- 履约单（按仓库拆分，创建时在库存模块创建出库单锁定库存）
- 包裹（履约单 1:N 包裹，打包→交接物流）
- 跨模块联动：创建履约单→库存出库单锁定，取消履约单→库存出库单释放，包裹交接→库存出库单确认+物流创建运单
- 错误码 2001-2010

### 物流模块（waves-logistics, port 8088）
- 物流渠道管理（支持物流属性过滤：普货/带电/带磁/危险品）
- 运费模板（首重/续重阶梯计费）
- 运单管理（CREATED → LABEL_PRINTED → PICKED_UP → IN_TRANSIT → CUSTOMS_CLEARED → OUT_FOR_DELIVERY → DELIVERED → COMPLETED / EXCEPTION）
- 物流事件（手动录入轨迹，根据 statusCode 自动更新运单状态）
- 运费计算
- 错误码 6001-6011

---

## 模块依赖关系

```
                     ┌──────────────┐
                     │ waves-goods  │ 产品中心
                     │ (SPU/SKU/    │
                     │  Goods/属性) │
                     └──────┬───────┘
                            │
              ┌─────────────┼─────────────┐
              ▼             ▼             ▼
      ┌──────────┐  ┌──────────┐  ┌──────────┐
      │ purchase │  │inventory │  │  order   │ 销售订单
      │  采购    │  │  库存    │  │ 履约+包裹│
      └─────┬────┘  └────┬─────┘  └─────┬────┘
            │            │              │
            │ 收货→入库单 │ 出库单驱动   │ 创建履约单→出库单
            └───────────►│◄─────────────┘
                         │              │
                    出库单确认           │ 包裹交接物流
                         │              ▼
                         │      ┌──────────┐
                         └─────►│logistics │ 物流
                                │ 渠道+运单 │
                                │ 运费+轨迹 │
                                └──────────┘
```

## 服务与端口

| 模块 | 端口 | 说明 |
|------|------|------|
| waves-gateway | 8080 | API 网关 |
| waves-goods | 8081 | 产品中心 |
| waves-order | 8082 | 销售订单 + 履约 + 包裹 |
| waves-settlement | 8083 | 结算服务（待改造） |
| waves-base | 8084 | 基础服务 |
| waves-purchase | 8085 | 采购服务 |
| waves-inventory | 8086 | 库存服务 |
| waves-logistics | 8088 | 物流服务 |
| waves-stats | 8089 | 统计服务 |
| waves-order-sync | 8090 | 订单同步服务（外部平台拉单 + Mock） |
| waves-task | 8091 | 任务服务（导入/导出/后台任务 + xlsx） |

## 关键设计原则

- **单据驱动库存**：所有跨模块库存变动通过入库单/出库单驱动，不直接操作库存
- **单据编码引用**：模块间通过单据编码（purchaseOrderCode、outboundOrderCode 等）关联，不使用数据库 ID
- **在途由采购单追踪**：采购发运后 SHIPPED 状态追踪在途，库存模块不维护在途量
- **履约单驱动出库**：创建履约单时创建出库单锁定库存，包裹交接后确认出库单
- **统一响应格式**：所有 API 返回 ResponseDto\<T\>

## 持久化抽象

业务服务的存储访问通过 `waves-common` 中的 `Repository<T, ID>` 端口抽象，存储方式由 Spring Profile 切换：

- **当前**：`spring.profiles.active=in-memory`，每个业务模块的 `repository/` 包内有 `InMemory{Entity}Repository`（`ConcurrentHashMap` + `AtomicLong`）。
- **未来**：`@Profile("db")` 实现类接入 JPA / R2DBC / MongoDB（选型未定），服务层代码不动。
- **事务型仓储（`InventoryRepository` + `InventoryTransactionRepository`）**：`Inventory` 主表的键是 `(warehouseCode, skuCode)` 复合业务键，不继承通用 `Repository<T, Long>`。`synchronized(inv)` 块保留在 `InventoryService` 内，未来 DB 模式由 `@Version` 乐观锁或 `SELECT ... FOR UPDATE` 替换。
- **聚合子实体**：`ShipmentEvent`、`MultiPackageShipmentBox`、`BoxItem`、`TransferItem` 等子实体通过所属聚合根持久化，不单独建仓储，ID 由服务内的 `AtomicLong` 生成。

完整设计见 `docs/persistence-design.md`。

**DB 模式**：选型已确定为 **PostgreSQL 16 + Spring Data JPA + Flyway**。沿用本节端口抽象，每业务服务新增 `@Profile("db")` 的 `Jpa*Repository` 实现即可切换；服务层零改动。迁移脚本统一放仓库根 `db/migration/<service-name>/V*.sql`。完整方案见 `docs/postgresql-jpa-flyway-design.md`。

## 前端模块（waves-frontend）

独立 pnpm 工程（非 Maven 子模块），承载**后台管理系统**，覆盖商品/库存/采购/订单/物流/结算/调拨 7 大业务域。

- **技术栈**：Vite SPA + React 19 + TypeScript strict + TanStack Router/Query/Table + Zustand + RHF + Zod + Remeda + Tailwind v4 + shadcn/ui + Biome
- **FP 强度**：轻量 FP（Remeda + 原生 TS，不引入 fp-ts/Effect）
- **集成方式**：开发期 Vite dev proxy 转发 `/api/*` → gateway `:8080`；生产期 Nginx 反代，前端代码无感知
- **前后端契约**：Zod schemas 在 `src/lib/schemas/` 手写对齐后端 DTO；未来后端接入 springdoc-openapi 后切换自动生成
- **模块映射**：7 个前端路由组（`/goods`、`/inventory`、`/purchase`、`/orders`、`/logistics`、`/settlements`、`/transfers`）按 gateway 路由对应 9 个后端服务
- **部署形态**：静态资源，无 Node 运行时

完整设计见 `docs/frontend-architecture-design.md`。

## 实施优先级

| 优先级 | 模块 | 前置依赖 | 状态 |
|--------|------|----------|------|
| P0 | waves-inventory | waves-goods | 设计完成，待实现 |
| P0 | waves-purchase | waves-goods, waves-inventory | 设计完成，待实现 |
| P1 | waves-order 改造 | waves-goods, waves-inventory | 设计完成，待实现 |
| P2 | waves-logistics | waves-order | 设计完成，待实现 |
| P3 | waves-settlement 改造 | waves-order | 待设计 |
| P1 | waves-test | 所有业务模块 | 设计完成，待实现 |
| P1 | Kafka 消息集成 | 所有业务模块 | 待设计 |
| P2 | waves-stats | waves-order, waves-goods, Kafka | 待设计 |
| P1 | waves-order-sync（含 Mock） | waves-order, Kafka, waves-goods-client | 设计完成，待实现 |
| P2 | waves-task（导入/导出/后台） | 各业务模块（注册 Importer/Exporter） | 设计完成，待实现 |
| P0 | waves-frontend 基础设施 + goods pilot | waves-goods + gateway | 设计完成，待脚手架 |
| P1 | waves-frontend 业务模块全量 | 各业务服务可用 | 设计完成，待实现 |
| P1 | PostgreSQL + JPA + Flyway 接入 | 持久化抽象已完成 | 设计完成，待实现 |

---

## 测试模块（waves-test）

独立测试模块，对所有业务模块进行集成测试、接口测试、压力测试。

### 测试类型

| 类型 | 说明 | 工具/方式 |
|------|------|-----------|
| 接口测试 | 验证各模块 API 的正确性（正常流 + 异常流） | 测试脚本，校验 ResponseDto code |
| 集成测试 | 验证跨模块联动流程（采购→库存、订单→库存→物流等） | 按业务场景编排完整链路 |
| 压力测试 | 验证并发场景下的性能和正确性（库存超卖、订单并发等） | 并发请求，校验数据一致性 |

### 集成测试场景

| 场景 | 涉及模块 | 流程 |
|------|----------|------|
| 采购入库 | goods → purchase → inventory | 创建SKU → 创建供应商 → 采购单提交/确认/发运 → 收货确认 → 验证库存增加+流水 |
| 销售履约 | goods → order → inventory → logistics | 创建SKU → 创建订单 → 创建履约单 → 创建包裹 → 打包 → 交接物流 → 验证库存扣减+运单 |
| 订单取消 | order → inventory | 创建订单 → 创建履约单（锁定库存）→ 取消履约单 → 验证库存释放 |
| 采购退货 | purchase → inventory | 采购收货 → 创建退货单 → 验证出库单+库存扣减 |
| 库存质检 | inventory | 质检冻结 → 质检释放 → 验证库存类型转换+流水 |
| 库存盘点 | inventory | 盘点调整 → 验证余额变化+流水记录 |

### 压力测试场景

| 场景 | 并发点 | 校验 |
|------|--------|------|
| 库存锁定并发 | 多个履约单同时锁定同一 SKU | 可用库存不超扣 |
| 订单创建并发 | 同一 SKU 大量并发订单 | 库存锁定总量 = 订单总量 |
| 入库确认并发 | 多个入库单同时确认 | 库存增加总量正确 |
| 单据编码唯一性 | 并发创建同类单据 | 编码无重复 |

### 文件结构

```
waves-test/
├── pom.xml
└── src/
    ├── kotlin/cc/miaooo/waves/test/
    │   ├── api/                          # 接口测试
    │   │   ├── GoodsApiTest.kt
    │   │   ├── InventoryApiTest.kt
    │   │   ├── PurchaseApiTest.kt
    │   │   ├── OrderApiTest.kt
    │   │   └── LogisticsApiTest.kt
    │   ├── integration/                  # 集成测试
    │   │   ├── PurchaseToInventoryTest.kt
    │   │   ├── OrderToInventoryTest.kt
    │   │   ├── OrderToLogisticsTest.kt
    │   │   └── FullFlowTest.kt           # 采购→库存→订单→物流全链路
    │   ├── stress/                       # 压力测试
    │   │   ├── InventoryLockStressTest.kt
    │   │   ├── OrderCreateStressTest.kt
    │   │   └── InboundConcurrentTest.kt
    │   └── common/
    │       ├── TestClient.kt             # HTTP 请求封装
    │       └── TestData.kt               # 测试数据工厂
    └── resources/
        └── application.properties        # 各服务地址配置
```

---

## Kafka 消息集成

引入 Kafka 消息队列，实现领域之间的解耦隔离。将当前模块间的同步 REST 调用逐步改造为异步消息驱动。

### 当前架构（同步 REST 调用）

```
purchase ──REST──► inventory ──REST──► logistics
   │                  ▲                  ▲
   │                  │                  │
order ────REST────────┘──────────────────┘
```

**问题**：模块间强耦合，调用链路长，任一服务不可用会阻塞整个流程。

### 目标架构（消息驱动）

```
purchase ──► Kafka ──► inventory ──► Kafka ──► logistics
   │                       ▲                       ▲
   │                       │                       │
order ────► Kafka ─────────┘───────────────────────┘
```

**收益**：模块解耦、异步处理、削峰填谷、可靠投递。

### 消息 Topic 规划

| Topic | 生产者 | 消费者 | 说明 |
|-------|--------|--------|------|
| purchase.shipped | purchase | inventory | 采购已发运，通知库存模块 |
| purchase.received | purchase | inventory | 采购已收货，创建入库单 |
| purchase.returned | purchase | inventory | 采购已退货，创建出库单 |
| order.confirmed | order | inventory | 订单已确认，准备履约 |
| order.cancelled | order | inventory | 订单已取消，释放库存 |
| fulfillment.created | order | inventory | 履约单已创建，锁定库存 |
| fulfillment.cancelled | order | inventory | 履约单已取消，释放库存 |
| package.handed-over | order | inventory, logistics | 包裹已交接，出库 + 创建运单 |
| shipment.delivered | logistics | order | 运单已签收，更新订单状态 |
| shipment.exception | logistics | order | 运单异常，通知订单模块 |

### 实施策略

采用渐进式改造，不一次性替换所有 REST 调用：

**阶段一：基础设施搭建**
- 引入 Kafka 依赖（spring-kafka）
- waves-common 定义消息基类（MessagePayload）
- 各模块配置 Kafka 生产者/消费者

**阶段二：核心链路改造**
- 采购收货 → 入库（purchase.received）
- 履约单创建 → 锁库存（fulfillment.created）
- 包裹交接 → 出库 + 创建运单（package.handed-over）
- 运单签收 → 更新订单（shipment.delivered）

**阶段三：全量改造**
- 采购发运、采购退货、订单取消、运单异常等所有跨模块调用
- 消息幂等性保障（消费端去重）
- 消息重试与死信队列

---

## 统计服务（waves-stats）

独立统计服务（port 8089），消费 Kafka 消息，对 SKU 销量和平台业绩做近实时统计。

### 数据来源

通过 Kafka 消费各业务模块的事件消息，聚合计算统计指标：

| 数据源 Topic | 来源模块 | 统计用途 |
|-------------|----------|----------|
| order.confirmed | order | 订单量、销售额 |
| fulfillment.created | order | 履约效率 |
| package.handed-over | order | 发货量 |
| shipment.delivered | logistics | 签收量、物流时效 |
| shipment.exception | logistics | 异常率 |
| purchase.received | purchase | 采购入库量 |

### 统计维度

#### SKU 销量统计

| 指标 | 说明 | 粒度 |
|------|------|------|
| salesCount | 销售数量 | 按 SKU + 时间（时/日/月） |
| salesAmount | 销售金额 | 按 SKU + 时间 |
| orderCount | 关联订单数 | 按 SKU + 时间 |
| refundCount | 退货数量 | 按 SKU + 时间 |
| refundRate | 退货率 | 按 SKU + 时间 |

#### 平台业绩统计

| 指标 | 说明 | 粒度 |
|------|------|------|
| platformOrderCount | 平台订单量 | 按 salesPlatform + 时间 |
| platformSalesAmount | 平台销售额 | 按 salesPlatform + 时间 |
| platformAvgOrderValue | 平台客单价 | 按 salesPlatform + 时间 |
| fulfillmentRate | 履约率 | 按 salesPlatform + 时间 |
| deliveryRate | 签收率 | 按 salesPlatform + 时间 |
| avgDeliveryDays | 平均物流时效（天） | 按 salesPlatform + 时间 |

### API 设计

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/stats/sku-sales` | SKU 销量查询（支持 ?skuCode=&startDate=&endDate=） |
| GET | `/api/stats/sku-sales/ranking` | SKU 销量排行榜（支持 ?top=N&period=） |
| GET | `/api/stats/platform-performance` | 平台业绩查询（支持 ?platform=&startDate=&endDate=） |
| GET | `/api/stats/overview` | 全局总览（今日订单数、销售额、履约率、签收率） |

### 文件结构

```
waves-stats/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/stats/
    │   ├── WavesStatsApplication.kt
    │   ├── entity/
    │   │   ├── SkuSalesStats.kt            # SKU 销量统计（按小时粒度）
    │   │   └── PlatformStats.kt            # 平台业绩统计（按天粒度）
    │   ├── dto/
    │   │   └── StatsDto.kt
    │   ├── consumer/
    │   │   └── StatsEventConsumer.kt       # Kafka 消息消费 + 聚合
    │   ├── service/
    │   │   ├── SkuSalesStatsService.kt
    │   │   └── PlatformStatsService.kt
    │   └── controller/
    │       └── StatsController.kt
    └── resources/
        └── application.properties
```

### 配置

```properties
server.port=8089
spring.application.name=waves-stats
spring.kafka.bootstrap-servers=localhost:9092
spring.kafka.consumer.group-id=waves-stats
```

---

## 订单同步模块（waves-order-sync）

独立运行的订单同步服务（port 8090），从外部平台（Amazon / Shopify / eBay / Walmart / 独立站等）拉取订单，统一封装后通过 Kafka 投递给订单服务。每个平台对应一个 `OrderSynchronizer` 实现，互不影响。

### 设计目标

- **可插拔**：新增平台只需新增一个 `OrderSynchronizer` 实现 + 配置，无需改动订单服务
- **解耦**：同步器与订单服务通过 Kafka 事件解耦，订单服务不可用时不阻塞拉取
- **可配置**：触发节奏、批量大小、目标平台、SKU 池、价格区间等全部通过 `application.properties` 配置
- **可观测**：每轮同步打印拉取数、成功数、失败数，便于排查

### 架构

```
   ┌───────────────────────┐
   │  AmazonSynchronizer   │ ─┐
   ├───────────────────────┤  │     ┌──────────────┐     ┌──────────────────┐
   │  ShopifySynchronizer  │ ─┼────►│ SyncScheduler│ ──► │ PlatformOrder    │ ──► waves-order
   ├───────────────────────┤  │     │ (per impl)   │     │ Received (Kafka) │     (consumer)
   │  MockOrderSynchronizer│ ─┘     └──────────────┘     └──────────────────┘
   └───────────────────────┘
```

### 核心抽象

```kotlin
interface OrderSynchronizer {
    val platform: SalesPlatform
    fun pull(): List<PlatformOrder>     // 一轮拉取返回 0..N 个平台订单
}

data class PlatformOrder(
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val items: List<PlatformOrderItem>,
    val placedAt: LocalDateTime,
)

data class PlatformOrderItem(
    val skuCode: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
)
```

`PlatformOrderPublisher` 把 `PlatformOrder` 映射为 `PlatformOrderReceived` 事件后投递。`salesOrderCode` 由同步器生成（约定为 `${platform}-${platformOrderNo}`，Mock 同步器使用 `MOCK-<uuid>`），订单服务消费时按编码幂等去重。

### 事件契约（waves-common）

```kotlin
class PlatformOrderReceived(
    override val aggregateId: String,            // platformOrderNo
    override val payload: PlatformOrderPayload,
) : DomainEvent<String, PlatformOrderPayload>()

data class PlatformOrderPayload(
    val salesOrderCode: String,                  // waves 内部销售订单编码（同步器生成）
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val items: List<PlatformOrderItemPayload>,
    val placedAt: LocalDateTime,
)

data class PlatformOrderItemPayload(
    val skuCode: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
)
```

### MockOrder 同步器（首个实现）

`MockOrderSynchronizer` 是用于联调/压测的"假"同步器——不调用任何外部 API，按配置在本地生成订单。每个 `OrderSynchronizer` bean 由调度器按各自的间隔触发。

| 配置项 | 含义 | 默认值 |
|-------|------|------|
| `waves.sync.mock.enabled` | 是否启用 | `false` |
| `waves.sync.mock.interval-ms` | 触发间隔（毫秒） | `5000` |
| `waves.sync.mock.initial-delay-ms` | 启动后首次延迟 | `0` |
| `waves.sync.mock.batch-size` | 每次触发产生多少订单 | `1` |
| `waves.sync.mock.platforms` | 随机抽取的平台（逗号分隔） | `INDEPENDENT` |
| `waves.sync.mock.sku-pool` | 随机抽取的 SKU（逗号分隔），为空则从 goods 服务拉取 | (空) |
| `waves.sync.mock.sku-refresh-ms` | sku-pool 为空时从 goods 拉取的缓存时长 | `60000` |
| `waves.sync.mock.price-min` / `price-max` | 单价随机区间 | `10` / `1000` |
| `waves.sync.mock.qty-min` / `qty-max` | 每个 SKU 数量随机区间 | `1` / `5` |
| `waves.sync.mock.items-per-order-min` / `max` | 每单 SKU 数量随机区间 | `1` / `3` |
| `waves.sync.mock.code-prefix` | 生成 `salesOrderCode` 的前缀 | `MOCK-` |

### 文件结构

```
waves-order-sync/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/ordersync/
    │   ├── WavesOrderSyncApplication.kt      # @EnableScheduling
    │   ├── PlatformOrder.kt                  # 规范化模型
    │   ├── OrderSynchronizer.kt              # 端口接口
    │   ├── publishing/
    │   │   └── PlatformOrderPublisher.kt     # PlatformOrder -> PlatformOrderReceived
    │   ├── scheduler/
    │   │   └── SyncScheduler.kt              # 每个 synchronizer 一个 @Scheduled
    │   ├── mock/
    │   │   ├── MockOrderSynchronizer.kt      # @ConditionalOnProperty(mock.enabled)
    │   │   ├── MockOrderFactory.kt           # 随机订单生成
    │   │   ├── MockOrderProperties.kt        # @ConfigurationProperties
    │   │   └── SkuPoolLoader.kt              # 从 goods 拉取 SKU 池（带缓存）
    │   └── controller/
    │       └── SyncAdminController.kt        # GET /api/sync/status, POST /api/sync/trigger/{platform}
    └── resources/
        └── application.properties
```

### 订单服务消费侧改造

- 新增 `PlatformOrderConsumer`（`@KafkaListener(topics=["PlatformOrderReceived"], groupId="waves-order")`）。
- `SalesOrderService` 增加 `createIfAbsent(request)`：若 `salesOrderCode` 已存在则直接返回现有订单，保证消费幂等（Kafka 重投递时跳过）。
- `application.properties` 增加 consumer 配置 + `waves.eventing.consumer.enabled=true`。

### Topic 规划补充

| Topic | 生产者 | 消费者 | 说明 |
|-------|--------|--------|------|
| `PlatformOrderReceived` | waves-order-sync | waves-order | 平台订单已拉取，订单服务幂等创建 |

---

## 任务模块（waves-task）

独立运行的任务服务（port 8091），统一管理导入任务、导出任务、后台任务的生命周期与执行。支持 xlsx 文件格式；导入失败行需要带原因回写，便于业务方排查。

### 设计目标

- **统一入口**：所有异步任务在一个服务里查/管，避免散落在各业务模块
- **handler 可插拔**：业务模块（goods / inventory / order …）通过实现 `Importer` / `Exporter` / `BackgroundJob` 接口接入，任务服务本身不耦合业务语义
- **失败可追溯**：导入任务的每一行失败都带原因，输出独立 xlsx 报告供下载
- **文件标准格式**：导入/导出统一走 `.xlsx`（Apache POI），文件存本地 / S3 兼容存储（profile 切换）

### 任务类型

| 类型 | 触发方 | 输入 | 输出 | 状态可达 |
|------|--------|------|------|---------|
| 导入任务 (IMPORT) | 用户上传 xlsx | xlsx 文件 | 成功率统计 + 失败明细 xlsx | PENDING / RUNNING / SUCCESS / FAILED / **PARTIAL_SUCCESS** |
| 导出任务 (EXPORT) | 用户点导出 | 查询参数 | xlsx 文件（下载链接） | PENDING / RUNNING / SUCCESS / FAILED |
| 后台任务 (BACKGROUND) | 系统调度/事件触发 | JSON 参数 | JSON 结果（或无） | PENDING / RUNNING / SUCCESS / FAILED |

### 状态机

```
PENDING ──启动──► RUNNING ──全部成功──► SUCCESS
                     │
                     ├───部分失败──► PARTIAL_SUCCESS   (仅 IMPORT)
                     │
                     └───全部失败/异常──► FAILED
```

- `PENDING`（未开始）：任务已建，等执行器拾取
- `RUNNING`（执行中）：执行器持有，更新 `progress` 与 `processedRows`
- `SUCCESS`（完成）：所有行/步骤成功
- `PARTIAL_SUCCESS`（部分成功）：仅 IMPORT 可达——至少一行成功且至少一行失败。失败行写入 `failureReportUrl` 指向的 xlsx，每行带 `rowIndex + raw + reason`
- `FAILED`（失败）：执行抛异常；或校验阶段出现 `fatal` 违规（表头错、文件结构错）；或导出/后台任务任意步骤失败

### 核心抽象

导入采用 **三阶段** 设计：解析 → 校验 → 执行。校验阶段独立于执行，让"数据问题"（校验失败）和"业务失败"（执行抛错）分开记录，业务方拿到失败报告能直接看出该改哪一行。

```kotlin
interface Importer<T> {
    val type: String                                       // 业务类型，如 "goods.sku"

    /** 1. 解析：xlsx → 行模型列表。文件损坏/空文件应抛异常 → 整任务 FAILED。 */
    fun parse(stream: InputStream): List<T>

    /**
     * 2. 校验：在 execute 之前整体校验，返回违规列表（空 = 全部通过）。
     * 适用：表头一致性、文件内重复行、与已有数据冲突、字段格式等。
     * 失败语义见 [Violation.fatal]：
     *   - fatal=true：批级问题（表头错、文件结构错），整任务直接 FAILED
     *   - fatal=false：行级问题（重复、格式），仅把对应行标 invalid 跳过 execute
     */
    fun validate(rows: List<T>): List<Violation>

    /** 3. 执行：仅对校验通过的行调用，做实际服务调用。 */
    fun execute(item: T): ImportRowResult
}

interface Exporter {
    val type: String                                       // 如 "inventory.snapshot"
    fun query(params: Map<String, String>): List<Any>      // 查数据
    fun render(rows: List<Any>, out: OutputStream)         // 渲染成 xlsx
}

interface BackgroundJob {
    val type: String                                       // 如 "settlement.batch"
    fun run(params: Map<String, String>): JobResult
}

/** 单条校验违规。 */
data class Violation(
    val rowIndex: Int,            // -1 表示批级问题（无法定位到某行，如表头错）
    val field: String?,           // 出错字段名，可空
    val reason: String,           // 人可读的原因
    val fatal: Boolean,           // true=整任务 FAILED；false=仅该行跳过 execute
)

sealed class ImportRowResult {
    data class Success(val id: String) : ImportRowResult()
    data class Failure(val reason: String) : ImportRowResult()
}
```

业务模块在自身服务里实现这些接口并注册成 bean；任务服务通过 Feign（或 in-process，若同进程部署）调用 handler。

### 导入执行流程

```
1. 下载 xlsx
2. importer.parse(stream) → rows
       抛异常 → 整任务 FAILED（写 errorMessage）
3. importer.validate(rows) → violations
       任何 fatal=true → 整任务 FAILED（violations 写 errorMessage + 失败报告）
       非致命 violations 按 rowIndex 收集 → 这些行直接跳到失败报告，不进入 execute
4. for row in (rows - 非致命违规行):
       result = importer.execute(row)
       result match:
         Success → 计入成功
         Failure(reason) → 写入失败报告（rowIndex + raw + reason）
       每行结束后刷新 processedRows / failedRows
5. 汇总：
       totalRows     = rows.size
       failedRows    = 非致命 violation 行数 + execute 失败行数
       status        = when {
                         failedRows == 0                      → SUCCESS
                         failedRows == totalRows              → FAILED
                         else                                  → PARTIAL_SUCCESS
                       }
6. 写失败报告 xlsx（仅 PARTIAL_SUCCESS / FAILED-with-violations）
```

`execute` 内部不应再做"应该在校验阶段做的检查"——校验是 contract 的闸门，越过闸门的数据默认可直接落库；运行时错误（DB 约束、网络）才是 execute 的失败语义。

### 任务实体

```kotlin
class Task : BaseEntity() {
    var taskCode: String              // 业务编码，幂等键
    var type: String                  // handler type，路由到具体业务实现
    var category: TaskCategory        // IMPORT / EXPORT / BACKGROUND
    var status: TaskStatus            // PENDING / RUNNING / SUCCESS / FAILED / PARTIAL_SUCCESS
    var inputFileUrl: String?         // 上传的 xlsx（IMPORT）
    var outputFileUrl: String?        // 产出的 xlsx（EXPORT）或失败报告（IMPORT PARTIAL_SUCCESS）
    var paramsJson: String            // 业务参数
    var totalRows: Int                // 总行数（IMPORT/EXPORT）
    var processedRows: Int            // 已处理行数
    var failedRows: Int               // 失败行数
    var startedAt: LocalDateTime?
    var finishedAt: LocalDateTime?
    var errorMessage: String?         // FAILED 时记录异常摘要
}
```

### API 设计

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/task/import` | 上传 xlsx 创建导入任务（multipart），返回 taskCode |
| POST | `/api/task/export` | 创建导出任务，传入 handler type + 查询参数 |
| POST | `/api/task/background` | 创建后台任务，传入 handler type + JSON 参数 |
| GET | `/api/task/{taskCode}` | 查任务详情（状态、进度、文件 URL） |
| GET | `/api/task` | 按类型/状态列表查询 |
| GET | `/api/task/{taskCode}/result` | 下载产物 xlsx（EXPORT）或失败报告 xlsx（IMPORT PARTIAL_SUCCESS） |
| POST | `/api/task/{taskCode}/cancel` | 取消（仅 PENDING / RUNNING 可取消） |

### 失败报告（IMPORT PARTIAL_SUCCESS / FAILED）

只要存在违规或执行失败就生成报告 xlsx，结构：

| rowIndex | field | stage | reason |
|----------|--------|-------|--------|
| -1 | header | VALIDATE | 缺少必填列：skuCode |              ← fatal，整任务 FAILED
| 5  | skuCode | VALIDATE | 文件内重复：SKU-X 已出现在第 3 行 |  ← 非致命，该行跳过 execute
| 12 | price | VALIDATE | price 必须大于 0 |                     ← 非致命
| 18 | - | EXECUTE | 服务调用失败：SKU Y 不存在 |                 ← execute 抛错

- `stage`：`VALIDATE`（校验阶段）或 `EXECUTE`（执行阶段）
- PARTIAL_SUCCESS：至少一行成功 + 至少一行失败
- FAILED：所有行失败，或出现 fatal 批级违规

业务方下载后可直接排查/修正/重试。

### 文件存储

通过 profile 切换：

- `local`（默认，开发期）：写到本地 `./data/task-files/`，URL 形如 `file:///...`
- `s3`（生产期）：上传到 S3 兼容对象存储（MinIO / OSS），返回预签名下载 URL

### 文件结构

```
waves-task/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/task/
    │   ├── WavesTaskApplication.kt
    │   ├── entity/Task.kt
    │   ├── enum/TaskCategory.kt
    │   ├── enum/TaskStatus.kt
    │   ├── dto/TaskDto.kt
    │   ├── repository/TaskRepository.kt
    │   ├── repository/InMemoryTaskRepository.kt
    │   ├── handler/
    │   │   ├── Importer.kt
    │   │   ├── Exporter.kt
    │   │   ├── BackgroundJob.kt
    │   │   └── HandlerRegistry.kt           # 按 type 路由到具体 handler bean
    │   ├── storage/
    │   │   ├── TaskStorage.kt               # 端口
    │   │   ├── LocalTaskStorage.kt          # @Profile("local")
    │   │   └── S3TaskStorage.kt             # @Profile("s3")
    │   ├── excel/
    │   │   ├── XlsxReader.kt                # Apache POI 封装
    │   │   └── XlsxWriter.kt
    │   ├── service/
    │   │   ├── TaskService.kt               # 生命周期 + 状态机
    │   │   ├── ImportExecutor.kt            # 解析 → 校验 → 执行 三阶段编排
    │   │   ├── ExportExecutor.kt
    │   │   └── BackgroundExecutor.kt
    │   ├── consumer/                        # （可选）监听领域事件触发后台任务
    │   └── controller/TaskController.kt
    └── resources/
        └── application.properties
```

### 关键设计决策

| 决策 | 选择 | 理由 |
|------|------|------|
| 集中服务 vs 库 + 各服务自治 | 集中服务（waves-task） | 用户一处看所有任务；handler 通过 Feign 回调业务模块 |
| 文件格式 | `.xlsx`（OOXML） | 业务方常用；Apache POI 生态成熟；CSV 不支持类型/公式 |
| 失败行存储 | 独立 xlsx 报告 | 比起 JSON 易分享，比改原文件不破坏原始数据 |
| `PARTIAL_SUCCESS` 仅 IMPORT | 是 | EXPORT / BACKGROUND 没有「部分失败」语义——要么出文件要么不出 |
| 异步执行模型 | `@Async + ThreadPoolTaskExecutor` | 任务量级不大；将来切 Kafka 由后台 worker 消费 |
| 大文件 | 流式 POI（SXSSF） | 单文件超过 ~10k 行时切换，避免 OOM |
| 导入分阶段 | parse → validate → execute 三阶段 | 校验是 contract 闸门：通过的数据可直接落库；校验失败与执行失败分开记录，报告更可读 |
| 校验 fatal/non-fatal | `Violation.fatal: Boolean` | 表头/结构错是批级 fatal（整任务 FAILED）；单行重复/格式错是 non-fatal（仅跳过该行） |

---

## 持久化 DB 模式（PostgreSQL + JPA + Flyway）

把当前 `@Profile("in-memory")` 的内存存储切换为真实数据库。沿用 `docs/persistence-design.md` 设计的 `Repository<T, ID>` 端口抽象，**业务服务层零改动**，每模块新增 `@Profile("db")` 的 `Jpa*Repository` 实现完成切换。

### 选型

- **数据库**：PostgreSQL 16（JSON 字段原生、严格 SQL 标准、生态成熟）
- **ORM**：Spring Data JPA（与现有 Repository 接口签名天然契合；已有 BaseEntity 可复用）
- **迁移工具**：Flyway（SQL-first，Spring Boot 原生集成）
- **隔离策略**：单 Postgres 容器 + 每服务独立 database（`waves_goods`、`waves_inventory`、… 共 8 个）

### 迁移脚本目录约定

```
db/migration/                    ← 仓库根，统一存放
├── waves-goods/
│   └── V1__init_schema.sql
├── waves-inventory/
│   └── V1__init_schema.sql
... 每服务一个子目录，从 V1 起编号，互不影响
```

每个业务服务的 Dockerfile `COPY db/migration/waves-<service> /app/db/migration/waves-<service>`；Spring 配置 `spring.flyway.locations=file:/app/db/migration/waves-<service>`。这样容器重启时 Flyway 自动按版本号顺序应用未执行的脚本。

### 实施阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| 0. 基础设施 | Postgres 容器 + 8 个 database init 脚本 + waves-common 加 JPA/Flyway/PG 驱动依赖 | psql 能连 8 个库 |
| 1. pilot | 选 `waves-goods`（实体最多、关系典型）跑通完整链路：实体注解 + `Jpa*Repository` + `V1__init_schema.sql` + `application-db.properties` | happy-path goods 相关步骤通过；`flyway_schema_history` 有记录 |
| 2. 简单 CRUD 批量 | inventory / logistics / transfer / order / settlement / purchase / task 7 个按 pilot 模板复制 | happy-path 全 22 步通过 |
| 3. Inventory 事务 | `Inventory` 实体加 `@Version`；服务层 `synchronized(inv)` 替换为乐观锁 + 重试 | 并发测试不超扣 |

完整设计（决策表、连接规划、JPA 注解规则、docker-compose 改造、验证策略、已知权衡）见 `docs/postgresql-jpa-flyway-design.md`。
