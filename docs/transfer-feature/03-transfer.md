# 调拨功能 · 调拨服务（waves-transfer，新模块）

> 新建独立微服务 waves-transfer（port 8087），作为调拨业务的编排者。所有库存变动通过 inventory-client 走
`OutboundOrder` / `InboundOrder`（详见 [01-inventory](./01-inventory.md)），所有货件通过
> logistics-client 走 `MultiPackageShipment`（详见 [02-logistics](./02-logistics.md)）。

## 依赖契约

- 跨服务对接契约：[00-contracts](./00-contracts.md)
- 库存侧行为：[01-inventory](./01-inventory.md)
- 物流侧行为：[02-logistics](./02-logistics.md)

## 改动总览

| # | 范围                                         | 改动                                             |
|---|--------------------------------------------|------------------------------------------------|
| 1 | `waves-transfer/**`                        | 整个新模块                                          |
| 2 | `waves-bom/pom.xml`                        | 注册 waves-transfer                              |
| 3 | `waves-gateway/.../application.properties` | 新增 `/api/transfer-order/**` + `/api/box/**` 路由 |

---

## 1. 状态机

### 1.1 TransferOrder

```
DRAFT ──confirm──▶ CONFIRMED ──dispatch(首次)──▶ DISPATCHING ──dispatch(全部)──▶ IN_TRANSIT ──delivery(全部)──▶ COMPLETED
   │                   │             │                    │
   └──cancel──▶ CANCELLED ◀──cancel──┘                   (不允许取消)
                  解锁
```

| 状态            | 含义                         | 驱动文档                                                         | 库存状态                                  |
|---------------|----------------------------|--------------------------------------------------------------|---------------------------------------|
| `DRAFT`       | 已创建，未审批                    | —                                                            | 未变动                                   |
| `CONFIRMED`   | 已审批，待装箱                    | 创建 `OB-TO-{transferCode}`（PROCESSING）                        | 源仓 available ↓、locked ↑               |
| `DISPATCHING` | 部分箱已交运                     | `confirmPartialOutboundOrder` + 每批一张 `IB-MPS-{shipmentCode}` | 已交运部分：源仓 locked ↓、目标仓 inTransit ↑     |
| `IN_TRANSIT`  | 全部箱已交运                     | OutboundOrder 整单 CONFIRMED                                   | 源仓 locked = 0；目标仓 inTransit = 全量      |
| `COMPLETED`   | 全部箱已签收                     | `confirmInboundOrder` 各 IB-MPS                               | 目标仓 inTransit ↓、available ↑           |
| `CANCELLED`   | 已取消（仅 DRAFT/CONFIRMED 可取消） | `cancelOutboundOrder(OB-TO-...)`                             | CONFIRMED 取消时：源仓 locked ↓、available ↑ |

### 1.2 Box

```
CREATED ──dispatch──▶ DISPATCHED ──shipment completed──▶ DELIVERED
```

Box 一旦 DISPATCHED 不可撤销（货物已物理离仓）。如确需退回，需走反向调拨。

### 1.3 状态推进规则（`TransferOrderService.refreshStatus`）

被 `dispatch` 和 `TransferShipmentConsumer` 调用：

- `confirm`：DRAFT → CONFIRMED（显式 API）
- `dispatch`：操作后扫描所有 Box
    - 任一 Box = DISPATCHED/DELIVERED 且有 Box = CREATED → 状态保持 `DISPATCHING`
    - 全部 Box = DISPATCHED 且有 Box 未 DELIVERED → `IN_TRANSIT`
    - 全部 Box = DELIVERED → `COMPLETED`，发布 `TransferCompleted`
- `cancel`：DRAFT/CONFIRMED → CANCELLED（DISPATCHING/IN_TRANSIT/COMPLETED 不允许）

```kotlin
fun refreshStatus(code: String) {
    val order = findByCode(code) ?: return
    val boxes = order.boxes
    val previousStatus = order.status

    order.status = when {
        boxes.all { it.status == BoxStatus.DELIVERED } -> TransferStatus.COMPLETED
        boxes.all { it.status != BoxStatus.CREATED } && boxes.any { it.status == BoxStatus.DISPATCHED } ->
            TransferStatus.IN_TRANSIT
        boxes.any { it.status != BoxStatus.CREATED } -> TransferStatus.DISPATCHING
        else -> order.status
    }

    // 派发量、签收量更新（按 Box 推导）
    order.items.forEach { item ->
        item.dispatchedQuantity = boxes.filter { it.status != BoxStatus.CREATED }
            .flatMap { it.items }.filter { it.skuCode == item.skuCode }.sumOf { it.quantity }
        item.deliveredQuantity = boxes.filter { it.status == BoxStatus.DELIVERED }
            .flatMap { it.items }.filter { it.skuCode == item.skuCode }.sumOf { it.quantity }
    }

    // 首次进入 COMPLETED 时发布事件
    if (previousStatus != TransferStatus.COMPLETED && order.status == TransferStatus.COMPLETED) {
        eventPublisher.publish(TransferCompleted(order.transferOrderCode, buildPayload(order)))
    }
}
```

---

## 2. 领域模型

### 2.1 TransferOrder

| 字段                                            | 类型                          | 说明                        |
|-----------------------------------------------|-----------------------------|---------------------------|
| `id`                                          | `Long?`                     | 主键                        |
| `transferOrderCode`                           | `String`                    | 调拨单编码，全局唯一                |
| `fromWarehouseCode`                           | `String`                    | 源仓库                       |
| `toWarehouseCode`                             | `String`                    | 目标仓库（≠ fromWarehouseCode） |
| `status`                                      | `TransferStatus`            | 默认 DRAFT                  |
| `items`                                       | `MutableList<TransferItem>` | 调拨明细                      |
| `boxes`                                       | `MutableList<Box>`          | 调拨箱列表                     |
| `outboundOrderCode`                           | `String?`                   | 源仓出库单号（CONFIRM 时填入）       |
| `remark`                                      | `String?`                   | 备注                        |
| `confirmedAt` / `completedAt` / `cancelledAt` | `LocalDateTime?`            | 时间戳                       |

继承 `BaseEntity`。

### 2.2 TransferItem

| 字段                   | 类型       | 说明             |
|----------------------|----------|----------------|
| `id`                 | `Long?`  | 主键             |
| `transferOrderCode`  | `String` | FK             |
| `skuCode`            | `String` | SKU            |
| `quantity`           | `Int`    | 调拨总量（创建后不可变）   |
| `dispatchedQuantity` | `Int`    | 已交运量（由 Box 推导） |
| `deliveredQuantity`  | `Int`    | 已签收量（由 Box 推导） |

### 2.3 Box

| 字段                             | 类型                     | 说明             |
|--------------------------------|------------------------|----------------|
| `id`                           | `Long?`                | 主键             |
| `boxCode`                      | `String`               | 箱号，全局唯一        |
| `transferOrderCode`            | `String`               | 所属调拨单（一箱只属一调拨） |
| `items`                        | `MutableList<BoxItem>` | 箱内明细（一箱可多 SKU） |
| `status`                       | `BoxStatus`            | 默认 CREATED     |
| `shipmentCode`                 | `String?`              | 多箱货件号（交运后填入）   |
| `dispatchedAt` / `deliveredAt` | `LocalDateTime?`       | 时间戳            |

### 2.4 BoxItem

| 字段         | 类型       | 说明   |
|------------|----------|------|
| `skuCode`  | `String` | SKU  |
| `quantity` | `Int`    | 本箱数量 |

---

## 3. 业务操作（`TransferOrderService`）

### 3.1 操作矩阵

| 操作                  | 状态转换                                               | 副作用                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
|---------------------|----------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `create(req)`       | (new) → DRAFT                                      | 校验仓库存在 + 不同（否则 `5017`）；校验 SKU；校验 qty > 0。**不动库存**。                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| `confirm(code)`     | DRAFT → CONFIRMED                                  | 调 inventory-client `createOutboundOrder`（`sourceType=TRANSFER`、`sourceCode=transferOrderCode`、`warehouseCode=fromWarehouse`、items=transfer.items）。OutboundOrderService.create 的 TRANSFER 分支会锁库（源仓 available ↓、locked ↑）。库存不足抛 `5004`。保存 outboundOrderCode 到 TransferOrder。                                                                                                                                                                                                                                                                                                |
| `addBox(code, req)` | CONFIRMED 不变                                       | 校验 transfer 处于 CONFIRMED；校验箱内 SKU 均在调拨明细内；校验本箱不超额（累计已装箱 ≤ quantity）。新增 Box（CREATED）。**不动库存**。                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `dispatch(req)`     | CONFIRMED → DISPATCHING 或 DISPATCHING → IN_TRANSIT | body 含 boxCodes + 物流参数（channel/country/zone/weight/attrs）。校验所有 box 的 `transfer.toWarehouseCode` 一致（否则 `5020`）。按顺序：①聚合本批箱明细，调 inventory-client `confirmPartialOutboundOrder(outboundOrderCode, items)`（源仓 locked ↓）；②调 inventory-client `createInboundOrder`（`sourceType=TRANSFER`、`sourceCode=shipmentCode`、`warehouseCode=toWarehouse`、items=本批明细），InboundOrderService.create 的 TRANSFER 分支会记在途（目标仓 inTransit ↑）；③调 logistics-client `createMultiPackageShipment`（携带 boxes + 物流参数），获得 shipmentCode + trackingNo；④回填 Box.shipmentCode、status=DISPATCHED；⑤`refreshStatus`。 |
| `cancel(code)`      | DRAFT/CONFIRMED → CANCELLED                        | 若 CONFIRMED：调 inventory-client `cancelOutboundOrder(outboundOrderCode)`，OutboundOrderService.cancel 的 TRANSFER 分支会解锁（源仓 locked ↓、available ↑）。DISPATCHING 及之后不允许（`5016`）。                                                                                                                                                                                                                                                                                                                                                                                                 |

### 3.2 InboundOrder 编码约定

为便于签收时回查，调拨创建的目标仓 InboundOrder 编码固定为 `IB-MPS-{shipmentCode}`。waves-inventory 的
`ShipmentCompletedConsumer` 会用这个编码 `confirmInboundOrder`
（见 [01-inventory §6](./01-inventory.md#6-shipmentcompletedconsumer异步消费)）。

### 3.3 装箱约束

- 一个调拨可装多箱
- 一箱可装多 SKU
- 一箱只能属一调拨
- 同 SKU 在所有箱内的累计 quantity ≤ TransferItem.quantity（防超装）
- 累计 = quantity 时该 SKU 装完，但仍可继续装其他 SKU

---

## 4. REST API（port 8087）

```
POST   /api/transfer-order                              创建（DRAFT）
GET    /api/transfer-order                              列表
GET    /api/transfer-order/code/{code}                  查询
PUT    /api/transfer-order/code/{code}/confirm          审批
PUT    /api/transfer-order/code/{code}/cancel           取消
POST   /api/transfer-order/code/{code}/boxes            新增箱
GET    /api/transfer-order/code/{code}/boxes            列出箱
POST   /api/transfer-order/dispatch                      交运（body: {boxCodes, channelCode, ...}）
GET    /api/box/code/{boxCode}                           查箱
```

### 4.1 创建调拨单

```json
POST /api/transfer-order
{
  "transferOrderCode": "TO-1",
  "fromWarehouseCode": "WH-A",
  "toWarehouseCode": "WH-B",
  "items": [
    {
      "skuCode": "SKU-A",
      "quantity": 10
    }
  ],
  "remark": "补货到华东仓"
}
```

### 4.2 装箱

```json
POST /api/transfer-order/code/TO-1/boxes
{
  "boxCode": "BOX-1",
  "items": [
    {
      "skuCode": "SKU-A",
      "quantity": 10
    }
  ]
}
```

### 4.3 交运

```json
POST /api/transfer-order/dispatch
{
  "boxCodes": [
    "BOX-1"
  ],
  "channelCode": "DHL",
  "destinationCountry": "US",
  "destinationZone": "北美",
  "weight": 1.5,
  "logisticsAttributes": []
}
```

返回：`{ shipmentCode, trackingNo }`（来自 logistics 创建的 MultiPackageShipment）。

---

## 5. 跨服务调用流程（端到端）

```
confirm(TO-1)
  └─▶ inventory.createOutboundOrder(OB-TO-TO-1, WH-A, TRANSFER, items)
        └─▶ InventoryService.lock  →  源仓 available ↓、locked ↑

dispatch({boxCodes:[BOX-1], channel:DHL, ...})
  ├─▶ inventory.confirmPartialOutboundOrder(OB-TO-TO-1, items)
  │     └─▶ InventoryService.outboundFromLocked  →  源仓 locked ↓
  ├─▶ inventory.createInboundOrder(IB-MPS-MPS-001, WH-B, TRANSFER, items)
  │     └─▶ InventoryService.inTransit  →  目标仓 inTransit ↑
  ├─▶ logistics.createMultiPackageShipment(MPS-001, boxes, WH-B, DHL, ...)
  │     └─▶ 返回 shipmentCode + trackingNo
  ├─▶ Box.status = DISPATCHED, Box.shipmentCode = MPS-001
  └─▶ refreshStatus(TO-1)

logistics.complete(MPS-001)
  └─▶ publish ShipmentCompleted

  [Kafka] waves-inventory consumer
  └─▶ inventory.confirmInboundOrder(IB-MPS-MPS-001)
        └─▶ InventoryService.inboundFromInTransit  →  目标仓 inTransit ↓、available ↑

  [Kafka] waves-transfer consumer
  ├─▶ Box.status = DELIVERED
  └─▶ refreshStatus(TO-1)  →  COMPLETED 时 publish TransferCompleted
```

---

## 6. 异步消费：`TransferShipmentConsumer`

waves-transfer 也消费 `ShipmentCompleted`（与 waves-inventory 并行，组 ID 不同）：

```kotlin
@Component
class TransferShipmentConsumer(
    private val transferOrderService: TransferOrderService,
    private val boxService: BoxService,
) {
    @KafkaListener(topics = ["ShipmentCompleted"], groupId = "waves-transfer")
    fun onShipmentCompleted(event: ShipmentCompleted) {
        // 更新所有相关 Box.status = DELIVERED
        event.payload.boxes.forEach { box ->
            boxService.markDelivered(box.boxCode)
        }
        // 推进 TransferOrder 状态
        event.payload.boxes.map { it.transferOrderCode }.distinct().forEach { code ->
            transferOrderService.refreshStatus(code)
        }
    }
}
```

两个消费者各自管理自己关心的状态：inventory 管库存，transfer 管业务单据。

---

## 7. 事件发布：`TransferCompleted`

`refreshStatus` 首次进入 COMPLETED 时发布（见 §1.3
代码末尾）。事件结构见 [00-contracts §4.2](./00-contracts.md#42-transfercompleted)。当前无消费者。

---

## 8. 模块配置

### 8.1 `pom.xml`

```xml

<dependencies>
  <dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-common</artifactId>
    <version>0.0.1-SNAPSHOT</version>
  </dependency>
  <dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-eventing</artifactId>
    <version>0.0.1-SNAPSHOT</version>
  </dependency>
  <dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-inventory-client</artifactId>
    <version>0.0.1-SNAPSHOT</version>
  </dependency>
  <dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-logistics-client</artifactId>
    <version>0.0.1-SNAPSHOT</version>
  </dependency>
  <dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-openfeign</artifactId>
  </dependency>
  <!-- + spring-boot-starter-web, validation, jackson-module-kotlin, kotlin-reflect 等（参考其他服务模块） -->
</dependencies>
```

`build` 段参考 `waves-settlement/pom.xml`（sourceDirectory = `src/main/kotlin` 等）。

### 8.2 `application.properties`

```properties
server.port=8087
spring.application.name=waves-transfer
inventory.service.url=http://localhost:8086
logistics.service.url=http://localhost:8088
# Kafka producer（发布 TransferCompleted）+ consumer（消费 ShipmentCompleted）
spring.kafka.bootstrap-servers=localhost:9092
spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer
spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer
spring.kafka.consumer.group-id=waves-transfer
spring.kafka.consumer.auto-offset-reset=earliest
spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer
spring.kafka.consumer.properties.spring.json.trusted.packages=cc.miaooo.waves.common.*
waves.eventing.consumer.enabled=true
```

### 8.3 `WavesTransferApplication.kt`

```kotlin
@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesTransferApplication

fun main(args: Array<String>) {
    runApplication<WavesTransferApplication>(*args)
}
```

### 8.4 `GlobalExceptionHandler`

参考其他服务模块（如 waves-inventory）的 `GlobalExceptionHandler.kt`，处理 `BusinessException` →
`ResponseDto` 映射。

### 8.5 waves-bom

注册 `waves-transfer`（无需 `waves-transfer-client`，当前没有别的服务反过来调 transfer）。

### 8.6 waves-gateway 路由

```properties
spring.cloud.gateway.routes[N].id=transfer-order-service
spring.cloud.gateway.routes[N].uri=http://localhost:8087
spring.cloud.gateway.routes[N].predicates[0]=Path=/api/transfer-order/**
spring.cloud.gateway.routes[N].filters[0]=RewritePath=/api/transfer-order/(?<segment>.*), /api/transfer-order/$\{segment}
spring.cloud.gateway.routes[N+1].id=box-service
spring.cloud.gateway.routes[N+1].uri=http://localhost:8087
spring.cloud.gateway.routes[N+1].predicates[0]=Path=/api/box/**
spring.cloud.gateway.routes[N+1].filters[0]=RewritePath=/api/box/(?<segment>.*), /api/box/$\{segment}
# 多箱货件路由在 02-logistics 范围，由该侧添加
```

---

## 9. 测试

### 9.1 集成测试 `TransferE2ETest`（waves-test，8 用例）

1. **Happy path**：create → confirm → addBox → dispatch → complete MPShipment → 验证源仓
   available=0、locked=0；目标仓 inTransit=0、available=qty；TransferOrder=COMPLETED。
2. **多箱分批交运**：装 2 箱 → 分两次 dispatch（每次 1 箱）→ 第一次后状态=DISPATCHING；第二次后=IN_TRANSIT。
3. **跨调拨合并交运**：建两个调拨（同目标仓）→ 各装 1 箱 → 一次 dispatch 同时交运 2 箱 → 创建一笔
   MultiPackageShipment，含 2 个 box。
4. **目标仓不一致拦截**：建两个调拨（不同目标仓）→ 试图合并交运失败，错误码 `5020`。
5. **部分签收**：2 箱 → 一并交运 → 调用 complete 后 2 箱均 DELIVERED、TransferOrder=COMPLETED。
6. **CONFIRMED 取消解锁**：confirm 后取消 → 验证源仓 available 恢复、locked=0。
7. **DISPATCHING 不可取消**：装 2 箱 → 交运 1 箱 → cancel 失败，错误码 `5016`。
8. **库存不足 confirm 失败**：源仓 seed=5 → 装 10 → confirm 失败，错误码 `5004`。

### 9.2 消费者单测 `TransferShipmentConsumerTest`（@EmbeddedKafka）

- 发 ShipmentCompleted 事件，验证 Box.status=DELIVERED
- 验证所有相关 transferOrder 的状态被推进

### 9.3 Mock 单测 `TransferOrderServiceTest`

- Mockito 验证：首次进入 COMPLETED 时 `eventPublisher.publish(TransferCompleted(...))` 被调用一次
- 非末批签收时不发布

---

## 10. 实施步骤（transfer 侧）

| 步骤 | 范围                                                                                      |
|----|-----------------------------------------------------------------------------------------|
| 1  | 创建 `waves-transfer` 模块骨架（pom、application.properties、Application、GlobalExceptionHandler） |
| 2  | 实现实体：`TransferOrder`、`TransferItem`、`Box`、`BoxItem`                                     |
| 3  | 实现 DTO（Create / Response / Dispatch 请求等）                                                |
| 4  | 实现 `TransferOrderService` + `BoxService`（操作矩阵 §3.1）                                     |
| 5  | 实现 `TransferOrderController` + `BoxController`                                          |
| 6  | 实现 `TransferShipmentConsumer`                                                           |
| 7  | 注册到 `waves-bom`                                                                         |
| 8  | 加 waves-gateway 路由                                                                      |
| 9  | 加 `TransferE2ETest` + 单测                                                                |

> 实施顺序：契约（[00](./00-contracts.md)）→ 库存扩展（[01](./01-inventory.md)）+
> 物流新增（[02](./02-logistics.md)）并行 → 本服务（[03](./03-transfer.md)）→ 集成测试。

---

## 11. 不在本次范围

- **跨公司调拨**（涉及结算与税务，超出当前单组织模型）
- **多级审批流**（当前仅单级 CONFIRMED）
- **运输损耗**（默认无损耗；如有，通过额外的 ADJUSTMENT 单独处理）
- **运费结算**：多箱货件完成后是否触发结算应付事件？当前不触发，与现有 `ShipmentService.complete` 的
  freight 流程保持独立；未来如需，可在 `MultiPackageShipmentService.complete` 中发布额外的 freight 事件
- **反向调拨**：货物到目的仓后若需退回，必须新建一张反向调拨单
- **调拨单合并/拆分**：调拨单创建后 items 不可变，仅可拆箱

---

## 12. 验收

- [ ] 8 个 E2E 用例全绿
- [ ] `TransferShipmentConsumerTest` 在 @EmbeddedKafka 下通过
- [ ] `TransferOrderServiceTest` 验证 `TransferCompleted` 在 COMPLETED 时发布且只发布一次
- [ ] 所有库存变动均可在 `InventoryTransaction` 流水中追溯（不出现「直接改 Inventory」的代码路径）
- [ ] 现有 SALES_ORDER / PURCHASE 流程不回归
