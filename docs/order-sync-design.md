# 订单同步模块设计（waves-order-sync）

## 背景与目标

waves-order 目前只能通过 REST API 由人工/外部系统手动创建销售订单。真实业务中，订单来自多个销售平台（Amazon / Shopify / eBay / Walmart / 独立站等），需要一个统一的「拉单」入口把外部订单同步进 waves。

本模块提供：

1. **`OrderSynchronizer` 端口**——每个外部平台一个实现，互不影响。
2. **`MockOrderSynchronizer`**——首个实现，按配置本地生成订单，供联调/压测使用，不依赖任何外部 API。
3. **Kafka 投递**——同步器不直接调 waves-order 的 API，而是发布 `PlatformOrderReceived` 事件，由订单服务消费幂等创建。

### 设计目标

- **可插拔**：新增平台只新增一个 `OrderSynchronizer` 实现 + 配置，订单服务零改动。
- **解耦**：同步器与订单服务通过 Kafka 事件解耦，订单服务不可用时不阻塞拉取。
- **可配置**：触发节奏、批量大小、目标平台、SKU 池、价格区间等全部通过 `application.properties` 配置。
- **可观测**：每轮同步打印拉取数、成功数、失败数，便于排查。
- **幂等**：消费侧按 `salesOrderCode` 去重，Kafka 重投递不重复创建订单。

---

## 整体架构

```
   ┌───────────────────────┐
   │  AmazonSynchronizer   │ ─┐
   ├───────────────────────┤  │     ┌──────────────┐     ┌──────────────────┐
   │  ShopifySynchronizer  │ ─┼────►│ SyncScheduler│ ──► │ PlatformOrder    │ ──► waves-order
   ├───────────────────────┤  │     │ (per impl)   │     │ Received (Kafka) │     (consumer)
   │  MockOrderSynchronizer│ ─┘     └──────────────┘     └──────────────────┘
   └───────────────────────┘
```

- 每个同步器由 `SyncScheduler` 按自己的间隔调度
- `PlatformOrderPublisher` 把 `PlatformOrder` 映射为 `PlatformOrderReceived` 事件，通过 `EventPublisher`（`waves-eventing`）投递到 Kafka
- 订单服务消费 `PlatformOrderReceived`，调用 `SalesOrderService.createIfAbsent` 幂等创建

---

## 核心抽象

### OrderSynchronizer 端口

```kotlin
interface OrderSynchronizer {
    val platform: SalesPlatform
    fun pull(): List<PlatformOrder>     // 一轮拉取返回 0..N 个外部订单
}
```

### PlatformOrder 规范化模型

```kotlin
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

`PlatformOrder` 是各平台订单的「规范表示」——平台同步器负责把平台原始响应映射进来；下游只跟这一个模型打交道。

### salesOrderCode 生成约定

- **真实平台同步器**：`${platform}-${platformOrderNo}`（天然幂等，同一外部订单多次拉取得到相同 code，消费侧按 code 去重）。
- **Mock 同步器**：`${prefix}${UUID}`（每次产生全新订单，不依赖外部状态）。

---

## 事件契约（waves-common）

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

- Topic 名 = `PlatformOrderReceived`（沿用 `KafkaEventPublisher` 默认：topic = `event::class.simpleName`）。
- 消息 key = `aggregateId`（`platformOrderNo`），保证同一外部订单的事件落到同一 partition，消费侧有序。
- 由 `EventingAutoConfiguration` 自动装配 `EventPublisher`，同步器只依赖 `EventPublisher` 端口，不直接依赖 `KafkaTemplate`。

---

## MockOrder 同步器配置

`MockOrderSynchronizer` 是用于联调/压测的「假」同步器——不调用任何外部 API，按配置在本地生成订单。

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

### 配置示例

```properties
# 启用 mock 同步器，每 3 秒生成 2 单
waves.sync.mock.enabled=true
waves.sync.mock.interval-ms=3000
waves.sync.mock.batch-size=2
waves.sync.mock.platforms=AMAZON,SHOPIFY,INDEPENDENT
waves.sync.mock.price-min=50
waves.sync.mock.price-max=500
waves.sync.mock.items-per-order-min=1
waves.sync.mock.items-per-order-max=4
```

`sku-pool` 留空时，`SkuPoolLoader` 通过 `GoodsFeignClient.listSkus()` 拉取在售 SKU 列表并缓存（缓存时长 `sku-refresh-ms`），避免每轮拉取都调 goods。

---

## 调度策略

每个 `OrderSynchronizer` bean 由调度器按各自的间隔触发。采用 `SchedulingConfigurer` 编程化注册：

```kotlin
@Configuration
@EnableScheduling
class SyncSchedulingConfig(
    private val synchronizers: List<OrderSynchronizer>,
    private val publisher: PlatformOrderPublisher,
) : SchedulingConfigurer {
    override fun configureTasks(taskRegistrar: ScheduledTaskRegistrar) {
        synchronizers.forEach { sync ->
            val interval = intervalOf(sync)           // 由同步器自报间隔
            taskRegistrar.addFixedDelayTask(
                { runCatching { publisher.publishAll(sync.pull()) }
                     .onFailure { log.warn("sync ${sync.platform} tick failed", it) } },
                Duration.ofMillis(interval),
            )
        }
    }
}
```

设计要点：

- 调度器只认 `OrderSynchronizer` 接口；新增平台同步器零改动调度层。
- 间隔由各同步器自报（`MockOrderProperties` 提供 `interval-ms`，真实平台可定义自己的拉取节奏，比如「每 15 分钟一次」）。
- 单轮失败不影响下一轮（catch + warn，不向上抛）。
- 默认串行（单线程 `TaskScheduler`）；若将来某平台并发拉取压力大，再切 `ThreadPoolTaskScheduler`。

---

## 订单服务消费侧改造

### 新增 PlatformOrderConsumer

```kotlin
@Component
class PlatformOrderConsumer(
    private val salesOrderService: SalesOrderService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["PlatformOrderReceived"], groupId = "waves-order")
    fun onPlatformOrder(event: PlatformOrderReceived) {
        val p = event.payload
        val req = CreateSalesOrderRequest(
            salesOrderCode = p.salesOrderCode,
            platformOrderNo = p.platformOrderNo,
            salesPlatform = p.salesPlatform,
            items = p.items.map {
                SalesOrderItemRequest(
                    skuCode = it.skuCode,
                    goodsId = null,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                )
            },
        )
        runCatching { salesOrderService.createIfAbsent(req) }
            .onFailure { log.warn("consume PlatformOrderReceived failed: ${p.salesOrderCode}", it) }
    }
}
```

### SalesOrderService 新增 createIfAbsent

```kotlin
fun createIfAbsent(request: CreateSalesOrderRequest): SalesOrderResponse {
    findByCode(request.salesOrderCode)?.let { return toResponse(it) }
    return create(request)
}
```

- 保留原 `create` 抛 `SALES_ORDER_CODE_DUPLICATE` 的行为，REST API 路径不变。
- `createIfAbsent` 专供 Kafka 消费者使用，天然幂等。

### SKU 校验

消费侧依然走 `validateSkus`，保持「订单 SKU 必须在 goods 存在」的现有约束。Mock 同步器通过 `SkuPoolLoader` 自动从 goods 拉取 SKU 池，避免无谓失败；真实平台同步器需自行保证 skuCode 与 goods 一致（或将失败订单落到坏单队列后续治理）。

### application.properties 补充

```properties
# 消费 PlatformOrderReceived
spring.kafka.consumer.group-id=waves-order
spring.kafka.consumer.auto-offset-reset=earliest
spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer
spring.kafka.consumer.properties.spring.json.trusted.packages=cc.miaooo.waves.common.*
waves.eventing.consumer.enabled=true       # 启用 DLT error handler（3 次重试后进死信队列）
```

---

## 失败与可观测性

### 失败链路

| 失败点 | 处理 |
|-------|------|
| 同步器 `pull()` 抛异常 | 调度器 catch + warn，下一轮继续 |
| `EventPublisher.publish()` 抛异常 | 同步器层 catch + warn，跳过本订单继续；publisher 对单条订单隔离 |
| 消费侧 `createIfAbsent` 抛 BusinessException | consumer catch + warn，不重抛 |
| 消费侧抛不可恢复异常 | `EventingConsumerAutoConfiguration` 的 `DefaultErrorHandler` 重试 3 次（间隔 1s），之后进 DLT |

### 可观测性

- `SyncAdminController` 提供：
  - `GET /api/sync/status`——返回各同步器最近一轮的 `lastTickAt / pulled / published / failed`。
  - `POST /api/sync/trigger/{platform}`——手动触发一轮（开发调试）。
- 每轮同步 INFO 日志：`sync tick: platform=mock, pulled=2, published=2, failed=0, elapsedMs=12`。

---

## 文件结构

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
    │   │   ├── SyncSchedulingConfig.kt       # SchedulingConfigurer 编程化注册
    │   │   └── SyncStats.kt                  # 每个同步器的最近一轮统计
    │   ├── mock/
    │   │   ├── MockOrderSynchronizer.kt      # @ConditionalOnProperty(mock.enabled)
    │   │   ├── MockOrderFactory.kt           # 随机订单生成
    │   │   ├── MockOrderProperties.kt        # @ConfigurationProperties
    │   │   └── SkuPoolLoader.kt              # 从 goods 拉取 SKU 池（带缓存）
    │   └── controller/
    │       └── SyncAdminController.kt
    └── resources/
        └── application.properties

waves-common/src/main/kotlin/cc/miaooo/waves/common/event/
└── PlatformOrderReceived.kt                  # 含 PlatformOrderPayload / PlatformOrderItemPayload

waves-order/src/main/kotlin/cc/miaooo/waves/order/
├── consumer/
│   └── PlatformOrderConsumer.kt              # 新增
└── service/
    └── SalesOrderService.kt                  # 新增 createIfAbsent

waves-gateway/src/main/resources/application.properties
└── 追加 /api/sync/** 路由 → localhost:8090
```

---

## 实施阶段

### Phase 1 — 事件契约（waves-common）

- 新增 `PlatformOrderReceived`、`PlatformOrderPayload`、`PlatformOrderItemPayload`
- 改动范围：`waves-common/src/main/kotlin/cc/miaooo/waves/common/event/`
- 验收：模块编译通过

### Phase 2 — 新建 waves-order-sync 模块（port 8090）

- 在 parent `pom.xml` 注册新模块
- 模块依赖：`waves-common`、`waves-eventing`、`waves-goods-client`、`spring-boot-starter-web`、`spring-boot-starter-validation`
- 按「文件结构」顺序产出代码：端口 → publisher → properties → factory → sku loader → synchronizer → scheduler → controller → application
- `application.properties` 含 Kafka producer 配置 + Mock 默认配置（`enabled=false`）
- gateway 追加 `/api/sync/**` 路由
- 验收：`./mvnw -pl waves-order-sync -am clean install` 通过；启动后无报错；不启用 mock 时不产生订单

### Phase 3 — 订单服务消费侧改造（waves-order）

- `SalesOrderService` 新增 `createIfAbsent`
- 新增 `PlatformOrderConsumer`
- `application.properties` 追加 consumer 配置 + `waves.eventing.consumer.enabled=true`
- 验收：单元测试覆盖 `createIfAbsent` 幂等；启动后能消费 `PlatformOrderReceived` 事件

### Phase 4 — 端到端验证

- 构建：`JAVA_HOME=/home/huyujing/.sdkman/candidates/java/21.0.8-graal ./mvnw clean install -DskipTests`
- `docker compose up -d` 启动 Kafka
- 启动顺序：goods（8081）→ order（8082）→ order-sync（8090）→ gateway（8080）
- 在 goods 造 2~3 个 SKU
- 把 `waves.sync.mock.enabled=true`、`batch-size=2`、`interval-ms=3000`
- 观察 `GET /api/sales-order` 持续出现 `MOCK-*` 订单
- 验证幂等：用 `kafka-console-producer` 重发同一条事件，订单不重复

### Phase 5 — 测试

- `MockOrderFactoryTest`——固定种子的随机生成，断言区间/平台分布
- `PlatformOrderPublisherTest`——mock `EventPublisher`，断言 topic/aggregateId/payload
- `SalesOrderServiceTest.createIfAbsent`——已存在直接返回，不存在走 create
- `PlatformOrderFlowTest`（放 `waves-test` 或 `waves-order` test scope）——嵌入式 Kafka / mock publisher，端到端断言订单被创建

---

## 关键决策记录

| 决策 | 选择 | 理由 |
|------|------|------|
| 同步器 vs 订单服务的关系 | 独立服务（waves-order-sync） | 同步器是「源」不是「汇」，独立部署/启停互不影响 |
| 通信方式 | Kafka 事件 | 解耦、削峰、订单服务不可用时不阻塞拉取 |
| `salesOrderCode` 生成方 | 同步器生成 | 平台同步器 `${platform}-${platformOrderNo}` 天然幂等；Mock 用 UUID |
| 调度实现 | `SchedulingConfigurer` 编程化 | 新增平台同步器零改动调度层 |
| SKU 校验位置 | 保留在订单服务消费侧 | 保持现有约束不变；Mock 通过 `SkuPoolLoader` 自动规避 |
| 消费失败处理 | 不重抛 + DLT | 单条坏消息不阻塞 partition；3 次重试后进死信队列治理 |
| Mock 启用方式 | `@ConditionalOnProperty` | 生产环境默认关闭，配置开启 |

---

## 与现有模块的关系

- **waves-common**：新增事件类，沿用 `DomainEvent` 基类。
- **waves-eventing**：复用 `EventPublisher` 端口和 `KafkaEventPublisher` 实现，零改动。
- **waves-order**：新增 consumer + service 方法，原有 REST API 不变。
- **waves-goods-client**：`MockOrderSynchronizer` 通过它拉取 SKU 池。
- **waves-gateway**：追加路由，对外暴露 `/api/sync/**`。
- **waves-stats**（未来）：可消费 `PlatformOrderReceived` 做平台订单量统计。
