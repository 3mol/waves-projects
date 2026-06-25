# 调拨功能 · 库存服务改动（waves-inventory）

> 扩展 waves-inventory 以支持调拨场景。**所有库存变动通过 `OutboundOrder` / `InboundOrder` 驱动**，不直接改 Inventory，不绕过流水（`InventoryTransaction`）。

## 依赖契约
跨服务对接的事件、错误码、Feign DTO 见 [00-contracts](./00-contracts.md)。本服务**消费** `ShipmentCompleted` 事件。

## 改动总览

| # | 文件 | 改动 |
|---|---|---|
| 1 | `entity/Inventory.kt` | 加 `inTransitQty` 字段 |
| 2 | `entity/OutboundOrderItem.kt` | 加 `confirmedQuantity` 字段（部分确认累计量） |
| 3 | `service/InventoryService.kt` | 加 `inTransit` / `inboundFromInTransit` 两个原语 |
| 4 | `service/OutboundOrderService.kt` | TRANSFER 分支：create 锁、confirm 从 locked 扣、cancel 解锁；新增 `confirmPartial` 方法 |
| 5 | `service/InboundOrderService.kt` | TRANSFER 分支：create 记在途、confirm 从在途入库 |
| 6 | `controller/OutboundOrderController.kt` | 新增 `PUT /api/outbound-order/code/{code}/confirm-partial` |
| 7 | `consumer/ShipmentCompletedConsumer.kt` | 新增：消费 ShipmentCompleted，按 shipmentCode 确认对应 InboundOrder |
| 8 | `pom.xml` + `application.properties` | 接入 waves-eventing + Kafka consumer 配置 |

---

## 1. 设计原则：不绕过出/入库单

所有库存变动必须由 `OutboundOrder` / `InboundOrder` 驱动，写入 `InventoryTransaction` 流水。本次**不新增直接改库存的方法**，而是扩展现有出/入库单对 `TRANSFER` source 的处理分支。

对照现状（`OutboundOrderService` / `InboundOrderService` 既有代码）：

| 文档·方法 | 现状（TRANSFER 分支） | 调拨需要的行为 |
|---|---|---|
| `OutboundOrder.create` | no-op | **锁库**：available ↓、locked ↑（与 SALES_ORDER 一致） |
| `OutboundOrder.confirm` | `outboundFromAvailable`（直扣可用） | **从 locked 扣减**：locked ↓ |
| `OutboundOrder.cancel` | no-op | **解锁**：locked ↓、available ↑ |
| `InboundOrder.create` | no-op | **记在途**：目标仓 inTransit ↑ |
| `InboundOrder.confirm` | `inbound` → available ↑ | **从在途入库**：inTransit ↓、available ↑ |

---

## 2. 实体改动

### 2.1 `Inventory` 加 `inTransitQty`

```kotlin
// entity/Inventory.kt
var inTransitQty: Int = 0
```

四量模型：

| 字段 | 含义 |
|---|---|
| `availableQty` | 可用 |
| `lockedQty` | 待发（已锁定） |
| `inTransitQty` | **在途**（已离源仓、未到目标仓） |
| `unavailableQty` | 不可用（损坏/质检） |

### 2.2 `OutboundOrderItem` 加 `confirmedQuantity`

```kotlin
// entity/OutboundOrderItem.kt
var confirmedQuantity: Int = 0   // 已部分确认量
```

支持一单分多批交运的部分确认语义。

---

## 3. `InventoryService` 新原语

与既有 `lock` / `outboundFromLocked` / `unlock` 同级，都写流水：

```kotlin
fun inTransit(warehouseCode: String, skuCode: String, qty: Int) {
    val inv = findOrCreate(warehouseCode, skuCode)
    inv.inTransitQty += qty
    recordTransaction(
        warehouseCode, skuCode,
        InventoryTxType.TRANSFER_IN_TRANSIT, QtyType.IN_TRANSIT, +qty,
    )
}

fun inboundFromInTransit(warehouseCode: String, skuCode: String, qty: Int) {
    val inv = findOrThrow(warehouseCode, skuCode)
    if (inv.inTransitQty < qty) throw BusinessException(INSUFFICIENT_IN_TRANSIT, "...")
    inv.inTransitQty -= qty
    inv.availableQty += qty
    recordTransaction(
        warehouseCode, skuCode,
        InventoryTxType.TRANSFER_IN, QtyType.IN_TRANSIT, -qty,
    )
    recordTransaction(
        warehouseCode, skuCode,
        InventoryTxType.TRANSFER_IN, QtyType.AVAILABLE, +qty,
    )
}
```

> 复用既有 `InventoryService.lock / outboundFromLocked / unlock`（SALES_ORDER 已验证），不重复实现。

---

## 4. `OutboundOrderService` 改动

### 4.1 三处分支扩展

把 TRANSFER 与 SALES_ORDER 同等对待（都走锁库链路）：

```kotlin
// create()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.lock(warehouseCode, it.skuCode, it.quantity) }
}

// confirm()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.outboundFromLocked(warehouseCode, it.skuCode, it.quantity) }
} else {
    items.forEach { inventoryService.outboundFromAvailable(...) }
}

// cancel()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.unlock(warehouseCode, it.skuCode, it.quantity) }
}
```

### 4.2 新增 `confirmPartial`

调拨一单分多批交运，源仓 OutboundOrder 需要支持多次部分扣减：

```kotlin
fun confirmPartial(outboundOrderCode: String, items: List<SkuQty>) {
    val order = findByCode(outboundOrderCode) ?: throw BusinessException(OUTBOUND_ORDER_NOT_FOUND, "...")
    require(order.status == OutboundOrderStatus.PROCESSING) { "出库单状态不允许部分确认" }

    items.forEach { sq ->
        val oi = order.items.firstOrNull { it.skuCode == sq.skuCode }
            ?: throw BusinessException(SKU_NOT_IN_ORDER, "...")
        if (oi.confirmedQuantity + sq.quantity > oi.quantity) {
            throw BusinessException(QTY_EXCEED, "超过出库单待发量")
        }
        inventoryService.outboundFromLocked(order.warehouseCode, sq.skuCode, sq.quantity)
        oi.confirmedQuantity += sq.quantity
    }

    // 全部明细确认完毕 → 整单 CONFIRMED
    if (order.items.all { it.confirmedQuantity == it.quantity }) {
        order.status = OutboundOrderStatus.CONFIRMED
    }
}
```

`SkuQty` 定义见 [00-contracts §3.1](./00-contracts.md#31-waves-inventory-client)。

### 4.3 控制器

```kotlin
// controller/OutboundOrderController.kt
@PutMapping("/code/{code}/confirm-partial")
fun confirmPartial(
    @PathVariable code: String,
    @RequestBody req: ConfirmPartialRequest,
): ResponseDto<Unit> = ResponseDto.ok(outboundOrderService.confirmPartial(code, req.items))
```

---

## 5. `InboundOrderService` 改动

TRANSFER 分支：create 记在途、confirm 从在途入库。

```kotlin
// create()
if (sourceType == TRANSFER) {
    items.forEach { inventoryService.inTransit(warehouseCode, it.skuCode, it.quantity) }
}

// confirm()
if (sourceType == TRANSFER) {
    items.forEach { inventoryService.inboundFromInTransit(warehouseCode, it.skuCode, it.quantity) }
} else {
    items.forEach { inventoryService.inbound(...) }
}
```

---

## 6. `ShipmentCompletedConsumer`（异步消费）

货件签收事件到达后，按 shipmentCode 找到对应的目标仓 InboundOrder 并确认它，由 InboundOrder 触发在途 → 可用：

```kotlin
// consumer/ShipmentCompletedConsumer.kt
@Component
class ShipmentCompletedConsumer(
    private val inboundOrderService: InboundOrderService,
) {
    @KafkaListener(topics = ["ShipmentCompleted"], groupId = "waves-inventory")
    fun onShipmentCompleted(event: ShipmentCompleted) {
        val inboundCode = "IB-MPS-${event.payload.shipmentCode}"
        inboundOrderService.confirm(inboundCode)
    }
}
```

> `IB-MPS-{shipmentCode}` 由 waves-transfer 在 DISPATCH 时通过 `createInboundOrder` 创建（见 [03-transfer §5](./03-transfer.md)）。本消费者只负责确认。

启用条件：`waves.eventing.consumer.enabled=true`（沿用既有约定）。

---

## 7. 端到端流水对照

| 时刻 | 业务动作 | waves-inventory 文档 | 库存变动（写入 InventoryTransaction） |
|---|---|---|---|
| CONFIRM | transfer.confirm | 创建 `OB-TO-{transferCode}`（PROCESSING） | 源仓 available ↓、locked ↑ |
| DISPATCH 首批 | transfer.dispatch | `confirmPartial(OB-TO-...)` + 创建 `IB-MPS-{shipmentCode}`（PROCESSING） | 源仓 locked ↓；目标仓 inTransit ↑ |
| DISPATCH 末批 | transfer.dispatch | `confirmPartial(OB-TO-...)` 全部确认完毕，整单 CONFIRMED；创建 `IB-MPS-{shipmentCode2}` | 同上 |
| 签收 | logistics.complete → ShipmentCompleted | `confirm(IB-MPS-{shipmentCode})` | 目标仓 inTransit ↓、available ↑ |
| CANCEL（CONFIRMED） | transfer.cancel | `cancel(OB-TO-{transferCode})` | 源仓 locked ↓、available ↑ |

---

## 8. 模块配置

### `pom.xml`

加 waves-eventing 依赖（带来 spring-kafka + `KafkaEventPublisher` + `EventingConsumerAutoConfiguration`）：

```xml
<dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-eventing</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
```

### `application.properties`

追加 Kafka consumer 配置（producer 不需要——本服务不发布事件）：

```properties
spring.kafka.consumer.group-id=waves-inventory
spring.kafka.consumer.auto-offset-reset=earliest
spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer
spring.kafka.consumer.properties.spring.json.trusted.packages=cc.miaooo.waves.common.*
waves.eventing.consumer.enabled=true
```

---

## 9. 测试

### 9.1 单元测试 `ShipmentCompletedConsumerTest`（@EmbeddedKafka）

- 发送 `ShipmentCompleted` 事件（payload 包含 destinationWarehouseCode + boxes + items）
- 断言：对应 `(warehouseCode, skuCode)` 的 Inventory `inTransitQty` ↓、`availableQty` ↑
- 断言：`InventoryTransaction` 流水写入了两条（IN_TRANSIT 负、AVAILABLE 正）

### 9.2 集成测试

由 [03-transfer §9](./03-transfer.md#9-测试) 的 `TransferE2ETest` 端到端覆盖（库存变动由调拨流程间接触发）。

---

## 10. 验收

- [ ] `OutboundOrderService.confirm` 对 TRANSFER 走 `outboundFromLocked`，不再走 `outboundFromAvailable`
- [ ] `OutboundOrderService.confirmPartial` 单元测试通过（部分确认 + 全部确认后整单 CONFIRMED）
- [ ] `InboundOrderService.confirm` 对 TRANSFER 走 `inboundFromInTransit`
- [ ] `InventoryService.inTransit` / `inboundFromInTransit` 写流水
- [ ] `ShipmentCompletedConsumerTest` 在 @EmbeddedKafka 下通过
- [ ] 现有 SALES_ORDER / PURCHASE_RECEIVE 流程不回归（既有集成测试全绿）
