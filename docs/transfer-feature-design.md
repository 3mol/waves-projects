# 库存调拨功能（waves-transfer）设计文档

## Context

仓库间货物调拨是仓储业务的核心场景之一。原计划把调拨做在 waves-inventory 内部闭环，但深入业务后发现调拨是一个完整的业务域（涉及调拨单、箱子、交运、在途跟踪、签收），且箱子（Box）作为独立实体概念大于销售包裹（Package）。因此将调拨独立为单独的微服务 **waves-transfer（port 8087）**，与 waves-inventory、waves-logistics 协同。

### 与原方案的关键变化

| 维度 | 原方案 | 新方案 |
|---|---|---|
| 服务边界 | 在 waves-inventory 内 | **独立服务 waves-transfer** |
| 容器单位 | TransferOrder 直发 | **Box（箱子）**，一调拨多箱，一箱可多 SKU；箱可跨调拨合并交运 |
| 库存模型 | available / locked / unavailable 三量 | **新增 inTransitQty（在途量）**，四量模型 |
| CONFIRMED 行为 | 仅校验不锁 | **锁库存**：源仓 available -= qty，locked += qty |
| 交运粒度 | 调拨单层 | **箱子层**，多箱合并交运（同目的仓） |
| 货件 | 复用现有 Shipment（单包裹） | **新增 MultiPackageShipment 多箱货件**，不动现有 Shipment |
| 签收回调 | 同步收货接口 | **异步事件 ShipmentCompleted → inventory 与 transfer 各自消费** |
| 状态机 | DRAFT → CONFIRMED → IN_TRANSIT → COMPLETED | **增加 DISPATCHING**：DRAFT → CONFIRMED → DISPATCHING → IN_TRANSIT → COMPLETED + CANCELLED |

---

## 整体架构

```
┌──────────────────┐       ┌──────────────────┐       ┌──────────────────┐
│  waves-transfer  │       │ waves-inventory  │       │ waves-logistics  │
│                  │       │                  │       │                  │
│  TransferOrder   │ CONFIRM → createOutbound │       │  Shipment (现有)  │
│  Box (箱子)       ├──────▶│  Order(TRANSFER) │       │  MultiPackageShipment (新)│
│                  │       │  → lock 源仓      │       │                  │
│                  │       │                  │       │                  │
│                  │ DISPATCH (sync Feign)   │       │                  │
│                  ├──────▶│ ① confirmPartial │       │                  │
│                  │       │   OutboundOrder  │       │                  │
│                  │       │   (源仓 locked ↓)│       │                  │
│                  │       │ ② createInbound  │       │                  │
│                  │       │   Order(TRANSFER)│       │                  │
│                  │       │   (目标 inTransit↑)│      │                  │
│                  │       │                  │       │                  │
│                  │ create MPShipment (Feign)│       │                  │
│                  ├──────────────────────────────▶  │                  │
│                  │◀───── shipmentCode ────────────┤                  │
│                  │       │                  │       │                  │
│                  │       │                  │       │  complete()      │
│                  │       │                  │◀──────┤  publish         │
│                  │       │ ShipmentCompleted event  │  ShipmentCompleted│
│                  │       │ confirmInbound   │       │                  │
│                  │◀──────│  (inTransit→avail)│       │                  │
│  Box.status 更新  │       │                  │       │                  │
│  TransferOrder   │       │                  │       │                  │
│  状态推进          │       │                  │       │                  │
└──────────────────┘       └──────────────────┘       └──────────────────┘
        │                                                    │
        │     Kafka topic: ShipmentCompleted                 │
        └────────────────────────────────────────────────────┘
```

> 所有的源仓扣减、目标仓增加都走 OutboundOrder / InboundOrder（写入 `InventoryTransaction` 流水），不直接改 Inventory。

### 涉及的模块清单

| 模块 | 改动类型 |
|---|---|
| **waves-common** | 新增枚举（TransferStatus / BoxStatus）、错误码、`ShipmentCompleted` 事件、`TransferCompleted` 事件 |
| **waves-inventory** | Inventory 加 `inTransitQty`；扩展 `OutboundOrderService` / `InboundOrderService` 对 TRANSFER 分支的处理（锁库/部分确认/在途入库）；新增 `OutboundOrder.confirmPartial`；新增 `ShipmentCompletedConsumer` 走 InboundOrder |
| **waves-logistics** | 新增 `MultiPackageShipment` 实体 + 控制器；complete() 发布事件 |
| **waves-transfer**（新模块） | TransferOrder、Box、TransferOrderService、BoxService、控制器 |
| **waves-inventory-client** | 复用既有 outbound/inbound 端点；新增 `confirmPartialOutboundOrder` 一个方法 |
| **waves-logistics-client** | 新增 Feign 接口：create-multi-package-shipment |
| **waves-bom** | 注册 waves-transfer |
| **waves-gateway** | 新增路由 `/api/transfer-order/**`、`/api/box/**`、`/api/multi-package-shipment/**` |
| **waves-test** | 新增 `TransferE2ETest`；`waves-inventory`、`waves-transfer` 各加一个 `@EmbeddedKafka` 消费者单测 |

---

## 1. 状态机

### TransferOrder 状态

```
DRAFT ──confirm──▶ CONFIRMED ──dispatch(首次)──▶ DISPATCHING ──dispatch(全部)──▶ IN_TRANSIT ──delivery(全部)──▶ COMPLETED
   │                   │             │                    │
   └──cancel──▶ CANCELLED ◀──cancel──┘                   (不允许取消)
                  解锁
```

| 状态 | 含义 | 驱动文档 | 库存状态 |
|---|---|---|---|
| `DRAFT` | 已创建，未审批 | — | 未变动 |
| `CONFIRMED` | 已审批，待装箱 | 创建 `OB-TO-{transferCode}`（PROCESSING） | 源仓 available ↓、locked ↑ |
| `DISPATCHING` | 部分箱已交运 | `confirmPartialOutboundOrder` + 每批一张 `IB-MPS-{shipmentCode}` | 已交运部分：源仓 locked ↓、目标仓 inTransit ↑ |
| `IN_TRANSIT` | 全部箱已交运 | OutboundOrder 整单 CONFIRMED | 源仓 locked = 0；目标仓 inTransit = 全量 |
| `COMPLETED` | 全部箱已签收 | `confirmInboundOrder` 各 IB-MPS | 目标仓 inTransit ↓、available ↑ |
| `CANCELLED` | 已取消（仅 DRAFT/CONFIRMED 可取消） | `cancelOutboundOrder(OB-TO-...)` | CONFIRMED 取消时：源仓 locked ↓、available ↑ |

### Box 状态

```
CREATED ──dispatch──▶ DISPATCHED ──shipment completed──▶ DELIVERED
```

Box 一旦 DISPATCHED 不可撤销（货物已物理离仓）。如确需退回，需走反向调拨。

### 状态推进规则（TransferOrderService 内部计算）

- `confirm`：DRAFT → CONFIRMED（显式 API）
- `dispatch`：操作后扫描所有 Box
  - 任一 Box = DISPATCHED/DELIVERED 且有 Box = CREATED → 状态保持 `DISPATCHING`
  - 全部 Box = DISPATCHED 且有 Box 未 DELIVERED → `IN_TRANSIT`
  - 全部 Box = DELIVERED → `COMPLETED`，发布 `TransferCompleted`
- `cancel`：DRAFT/CONFIRMED → CANCELLED（DISPATCHING/IN_TRANSIT/COMPLETED 不允许）

---

## 2. 领域模型

### 2.1 waves-common 新增枚举

```kotlin
// TransferStatus.kt
enum class TransferStatus { DRAFT, CONFIRMED, DISPATCHING, IN_TRANSIT, COMPLETED, CANCELLED }

// BoxStatus.kt
enum class BoxStatus { CREATED, DISPATCHED, DELIVERED }
```

### 2.2 waves-transfer 实体

**TransferOrder**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | Long? | 主键 |
| transferOrderCode | String | 调拨单编码，全局唯一 |
| fromWarehouseCode | String | 源仓库 |
| toWarehouseCode | String | 目标仓库（≠ fromWarehouseCode） |
| status | TransferStatus | 默认 DRAFT |
| items | MutableList\<TransferItem\> | 调拨明细 |
| boxes | MutableList\<Box\> | 调拨箱列表 |
| remark | String? | 备注 |
| confirmedAt / completedAt / cancelledAt | LocalDateTime? | 时间戳 |

**TransferItem**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | Long? | 主键 |
| transferOrderCode | String | FK |
| skuCode | String | SKU |
| quantity | Int | 调拨总量（创建后不可变） |
| dispatchedQuantity | Int | 已交运量（由 Box 推导） |
| deliveredQuantity | Int | 已签收量（由 Box 推导） |

**Box（箱子）**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | Long? | 主键 |
| boxCode | String | 箱号，全局唯一 |
| transferOrderCode | String | 所属调拨单（一箱只属一调拨） |
| items | List\<BoxItem\> | 箱内明细（一箱可多 SKU） |
| status | BoxStatus | 默认 CREATED |
| shipmentCode | String? | 多箱货件号（交运后填入） |
| dispatchedAt / deliveredAt | LocalDateTime? | 时间戳 |

**BoxItem**

| 字段 | 类型 | 说明 |
|---|---|---|
| skuCode | String | SKU |
| quantity | Int | 本箱数量 |

### 2.3 waves-inventory 实体扩展

`Inventory` 加一个字段：

```kotlin
var inTransitQty: Int = 0
```

四量模型：

| 字段 | 含义 |
|---|---|
| availableQty | 可用 |
| lockedQty | 待发（已锁定） |
| inTransitQty | **在途**（已离源仓、未到目标仓） |
| unavailableQty | 不可用（损坏/质检） |

### 2.4 waves-logistics 新增实体

**MultiPackageShipment**（多箱货件）

| 字段 | 类型 | 说明 |
|---|---|---|
| id | Long? | 主键 |
| shipmentCode | String | 货件号 |
| boxes | List\<MultiPackageShipmentBox\> | 多箱明细 |
| destinationWarehouseCode | String | 目标仓库（驱动库存回写） |
| channelCode | String | 物流渠道 |
| trackingNo | String | 跟踪号（自动生成） |
| freight | BigDecimal? | 运费 |
| status | ShipmentStatus | 复用现有枚举（CREATED → ... → COMPLETED） |
| logisticsAttributes | List\<String\> | 物流属性 |
| destinationCountry / destinationZone | String | 国家/区域（运费计算） |
| weight | BigDecimal? | 总重 |
| events | MutableList\<ShipmentEvent\> | 物流事件列表 |

**MultiPackageShipmentBox**

| 字段 | 类型 | 说明 |
|---|---|---|
| boxCode | String | 箱号 |
| transferOrderCode | String | 溯源 |
| items | List\<{skuCode, quantity}\> | 箱内明细 |

---

## 3. 错误码（5014–5020）

在 `waves-common/.../BusinessException.kt` 复用库存码段：

| 码 | 常量 | 含义 |
|---|---|---|
| 5014 | `TRANSFER_NOT_FOUND` | 调拨单不存在 |
| 5015 | `TRANSFER_CODE_DUPLICATE` | 调拨单编码重复 |
| 5016 | `TRANSFER_STATUS_INVALID` | 当前状态不允许此操作 |
| 5017 | `TRANSFER_SAME_WAREHOUSE` | 源仓与目标仓相同 |
| 5018 | `BOX_NOT_FOUND` | 箱子不存在 |
| 5019 | `BOX_CODE_DUPLICATE` | 箱号重复 |
| 5020 | `DISPATCH_DESTINATION_MISMATCH` | 交运时箱的目标仓不一致 |

---

## 4. 业务操作（waves-transfer）

新文件 `waves-transfer/src/main/kotlin/cc/miaooo/waves/transfer/service/TransferOrderService.kt`。

### 操作矩阵

| 操作 | 状态转换 | 副作用 |
|---|---|---|
| `create(req)` | (new) → DRAFT | 校验仓库存在 + 不同；校验 SKU；校验 qty > 0。**不动库存**。 |
| `confirm(code)` | DRAFT → CONFIRMED | 调 inventory-client `createOutboundOrder`（sourceType=TRANSFER、sourceCode=transferOrderCode、warehouseCode=fromWarehouse、items=transfer.items）。OutboundOrderService.create 的 TRANSFER 分支会锁库（源仓 available ↓、locked ↑）。库存不足抛 `5004`。保存 outboundOrderCode 到 TransferOrder。 |
| `addBox(code, req)` | CONFIRMED 不变 | 校验 transfer 处于 CONFIRMED；校验箱内 SKU 均在调拨明细内；校验本箱不超额（累计已装箱 ≤ quantity）。新增 Box（CREATED）。**不动库存**。 |
| `dispatch(req)` | CONFIRMED → DISPATCHING 或 DISPATCHING → IN_TRANSIT | body 含 boxCodes + 物流参数（channel/country/zone/weight/attrs）。校验所有 box 的 transfer.toWarehouseCode 一致（否则 `5020`）。按顺序：①聚合本批箱明细，调 inventory-client `confirmPartialOutboundOrder(outboundOrderCode, items)`（源仓 locked ↓）；②调 inventory-client `createInboundOrder`（sourceType=TRANSFER、sourceCode=shipmentCode 占位、warehouseCode=toWarehouse、items=本批明细），InboundOrderService.create 的 TRANSFER 分支会记在途（目标仓 inTransit ↑）；③调 logistics-client 创建 MultiPackageShipment；④回填 Box.shipmentCode、status=DISPATCHED；⑤refreshStatus。 |
| `cancel(code)` | DRAFT/CONFIRMED → CANCELLED | 若 CONFIRMED：调 inventory-client `cancelOutboundOrder(outboundOrderCode)`，OutboundOrderService.cancel 的 TRANSFER 分支会解锁（源仓 locked ↓、available ↑）。DISPATCHING 及之后不允许（`5016`）。 |

### 状态推进（私有方法 `refreshStatus(code)`）

被 `dispatch` 和 `ShipmentCompletedConsumer` 调用：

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

    // 派发量、签收量更新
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

### 装箱约束

- 一个调拨可装多箱
- 一箱可装多 SKU
- 一箱只能属一调拨
- 同 SKU 在所有箱内的累计 quantity ≤ TransferItem.quantity（防超装）
- 累计 = quantity 时该 SKU 装完，但仍可继续装其他 SKU

---

## 5. REST API

### waves-transfer (port 8087)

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

### waves-inventory (port 8086) — 新增/复用接口

```
# 复用现有 OutboundOrder / InboundOrder 端点（调拨通过它们驱动库存）：
POST   /api/outbound-order                              createOutboundOrder（TRANSFER 分支会锁库）
PUT    /api/outbound-order/code/{code}/confirm          全量确认（调拨不用）
PUT    /api/outbound-order/code/{code}/cancel           cancelOutboundOrder（TRANSFER 分支会解锁）
POST   /api/inbound-order                               createInboundOrder（TRANSFER 分支会记在途）
PUT    /api/inbound-order/code/{code}/confirm           confirmInboundOrder（TRANSFER 分支会从在途入库）

# 新增：部分确认（支持一单分批交运）
PUT    /api/outbound-order/code/{code}/confirm-partial  body: {items:[{skuCode, quantity}]}
```

### waves-logistics (port 8088) — 新增接口

```
POST   /api/multi-package-shipment                      创建多箱货件（返回 shipmentCode + trackingNo）
GET    /api/multi-package-shipment/code/{code}          查询
PUT    /api/multi-package-shipment/code/{code}/complete 货件签收
```

---

## 6. Feign Client 扩展

### waves-inventory-client

**复用现有方法**（已存在，调拨直接调）：

```kotlin
fun createOutboundOrder(req: CreateOutboundOrderRequest): ResponseDto<OutboundOrderResponse>
fun cancelOutboundOrder(code: String): ResponseDto<Unit>
fun createInboundOrder(req: CreateInboundOrderRequest): ResponseDto<InboundOrderResponse>
fun confirmInboundOrder(code: String): ResponseDto<InboundOrderResponse>
```

**新增方法**：

```kotlin
@PutMapping("/api/outbound-order/code/{code}/confirm-partial")
fun confirmPartialOutboundOrder(
    @PathVariable code: String,
    @RequestBody req: ConfirmPartialRequest,
): ResponseDto<Unit>
```

DTO：

```kotlin
data class ConfirmPartialRequest(val items: List<SkuQty>)
data class SkuQty(val skuCode: String, val quantity: Int)
```

### waves-logistics-client

```kotlin
@PostMapping("/api/multi-package-shipment")
fun createMultiPackageShipment(
    @RequestBody req: CreateMultiPackageShipmentRequest,
): ResponseDto<MultiPackageShipmentClientResponse>
```

DTO：

```kotlin
data class CreateMultiPackageShipmentRequest(
    val shipmentCode: String,
    val boxes: List<MultiPackageShipmentBoxDto>,
    val destinationWarehouseCode: String,
    val channelCode: String,
    val destinationCountry: String,
    val destinationZone: String,
    val weight: BigDecimal?,
    val logisticsAttributes: List<String> = emptyList(),
)

data class MultiPackageShipmentBoxDto(
    val boxCode: String,
    val transferOrderCode: String,
    val items: List<SkuQty>,
)

data class MultiPackageShipmentClientResponse(
    val shipmentCode: String,
    val trackingNo: String,
)
```

---

## 7. 库存操作（waves-inventory）

### 设计原则：不绕过出/入库单

所有库存变动必须由 `OutboundOrder` / `InboundOrder` 驱动，写入 `InventoryTransaction` 流水。本次不新增直接改库存的方法（不重蹈 `lockByTransfer` / `dispatchByTransfer` 覆辙），而是**扩展现有出/入库单对 `TRANSFER` source 的处理分支**。

对照现状（来自 `OutboundOrderService` / `InboundOrderService`）：

| 文档 | 现状（TRANSFER 分支） | 调拨需要的行为 |
|---|---|---|
| `OutboundOrder.create` | no-op（不锁） | **锁库**：available ↓、locked ↑（与 SALES_ORDER 一致） |
| `OutboundOrder.confirm` | `outboundFromAvailable` | **从 locked 扣减**：locked ↓ |
| `OutboundOrder.cancel` | no-op | **解锁**：locked ↓、available ↑ |
| `InboundOrder.create` | no-op | **记在途**：目标仓 inTransit ↑ |
| `InboundOrder.confirm` | `inbound` → available ↑ | **从在途入库**：inTransit ↓、available ↑ |

### 改动点 1：`OutboundOrderService` 三处分支

在条件判断里把 TRANSFER 与 SALES_ORDER 同等对待（都走锁库链路）：

```kotlin
// OutboundOrderService.create()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.lock(warehouseCode, it.skuCode, it.quantity) }
}

// OutboundOrderService.confirm()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.outboundFromLocked(warehouseCode, it.skuCode, it.quantity) }
} else {
    items.forEach { inventoryService.outboundFromAvailable(...) }
}

// OutboundOrderService.cancel()
if (sourceType == SALES_ORDER || sourceType == TRANSFER) {
    items.forEach { inventoryService.unlock(warehouseCode, it.skuCode, it.quantity) }
}
```

> 既有 `InventoryService.lock / outboundFromLocked / unlock` 三个原语 SALES_ORDER 已经验证过，调拨直接复用，不新增任何直接改库存的方法。

### 改动点 2：`OutboundOrder` 支持部分确认

调拨允许一单分多箱交运，单张源仓 OutboundOrder 需要支持多次部分扣减。给 `OutboundOrderItem` 加一个累计字段：

```kotlin
// OutboundOrderItem.kt
var confirmedQuantity: Int = 0   // 已部分确认量
```

新增服务方法 + 控制器接口：

```kotlin
// OutboundOrderService.confirmPartial(code, items)
fun confirmPartial(outboundOrderCode: String, items: List<SkuQty>) {
    val order = findByCode(outboundOrderCode) ?: throw BusinessException(...)
    require(order.status == OutboundOrderStatus.PROCESSING) { ... }
    items.forEach { sq ->
        val oi = order.items.first { it.skuCode == sq.skuCode }
        require(oi.confirmedQuantity + sq.quantity <= oi.quantity) { "超过出库单待发量" }
        inventoryService.outboundFromLocked(order.warehouseCode, sq.skuCode, sq.quantity)
        oi.confirmedQuantity += sq.quantity
    }
    // 全部明细确认完毕 → 整单 CONFIRMED
    if (order.items.all { it.confirmedQuantity == it.quantity }) {
        order.status = OutboundOrderStatus.CONFIRMED
    }
}
```

### 改动点 3：`InboundOrderService` TRANSFER 分支

```kotlin
// InboundOrderService.create()
if (sourceType == TRANSFER) {
    items.forEach { inventoryService.inTransit(warehouseCode, it.skuCode, it.quantity) }
}

// InboundOrderService.confirm()
if (sourceType == TRANSFER) {
    items.forEach { inventoryService.inboundFromInTransit(warehouseCode, it.skuCode, it.quantity) }
} else {
    items.forEach { inventoryService.inbound(...) }
}
```

对应新增两个 `InventoryService` 原语（与既有 `lock` / `outboundFromLocked` 同级，都写流水）：

```kotlin
fun inTransit(warehouseCode: String, skuCode: String, qty: Int) {
    val inv = findOrCreate(warehouseCode, skuCode)
    inv.inTransitQty += qty
    recordTransaction(warehouseCode, skuCode, InventoryTxType.TRANSFER_IN_TRANSIT, QtyType.IN_TRANSIT, +qty)
}

fun inboundFromInTransit(warehouseCode: String, skuCode: String, qty: Int) {
    val inv = findOrThrow(warehouseCode, skuCode)
    if (inv.inTransitQty < qty) throw BusinessException(INSUFFICIENT_IN_TRANSIT, "...")
    inv.inTransitQty -= qty
    inv.availableQty += qty
    recordTransaction(warehouseCode, skuCode, InventoryTxType.TRANSFER_IN, QtyType.IN_TRANSIT, -qty)
    recordTransaction(warehouseCode, skuCode, InventoryTxType.TRANSFER_IN, QtyType.AVAILABLE, +qty)
}
```

> 复用既有 `InventoryTxType.TRANSFER_IN` / 新增 `TRANSFER_IN_TRANSIT`；既有 `QtyType` 加 `IN_TRANSIT`。

### 改动点 4：`ShipmentCompletedConsumer` 走 InboundOrder

货件签收事件到达后，按 shipmentCode 找到对应的目标仓 InboundOrder 并确认它，由 InboundOrder 触发在途 → 可用：

```kotlin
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

启用条件：`waves.eventing.consumer.enabled=true`（沿用既有约定）。

### 端到端流水对照

| 时刻 | 业务动作 | waves-inventory 文档 | 库存变动（写入 InventoryTransaction） |
|---|---|---|---|
| CONFIRM | transfer.confirm | 创建 OB-TO-{transferCode}（PROCESSING） | 源仓 available ↓、locked ↑ |
| DISPATCH 首批 | transfer.dispatch | confirmPartial(OB-TO-...) + 创建 IB-MPS-{shipmentCode}（PROCESSING） | 源仓 locked ↓；目标仓 inTransit ↑ |
| DISPATCH 末批 | transfer.dispatch | confirmPartial(OB-TO-...) 全部确认完毕，整单 CONFIRMED；创建 IB-MPS-{shipmentCode2} | 同上 |
| 签收 | logistics.complete → ShipmentCompleted | confirm(IB-MPS-{shipmentCode}) | 目标仓 inTransit ↓、available ↑ |
| CANCEL（CONFIRMED） | transfer.cancel | cancel(OB-TO-{transferCode}) | 源仓 locked ↓、available ↑ |

---

## 8. 多箱货件（waves-logistics）

### MultiPackageShipmentService

```kotlin
fun create(req: CreateMultiPackageShipmentRequest): ... {
    // 校验渠道存在、启用
    // 计算运费（沿用 FreightCalculationService）
    // 生成 trackingNo
    // 持久化
}

fun complete(code: String): ... {
    val s = findByCode(code) ?: throw BusinessException(...)
    s.status = ShipmentStatus.COMPLETED
    // 发布 ShipmentCompleted 事件
    eventPublisher.publish(ShipmentCompleted(
        aggregateId = s.shipmentCode,
        payload = ShipmentCompletedPayload(
            shipmentCode = s.shipmentCode,
            destinationWarehouseCode = s.destinationWarehouseCode,
            boxes = s.boxes.map { ShipmentBoxPayload(it.boxCode, it.transferOrderCode, it.items) },
        ),
    ))
}
```

### ShipmentCompleted 事件

```kotlin
// waves-common/event/ShipmentCompleted.kt
class ShipmentCompleted(
    override val aggregateId: String,
    override val payload: ShipmentCompletedPayload,
) : DomainEvent<String, ShipmentCompletedPayload>()

data class ShipmentCompletedPayload(
    val shipmentCode: String,
    val destinationWarehouseCode: String,
    val boxes: List<ShipmentBoxPayload>,
)

data class ShipmentBoxPayload(
    val boxCode: String,
    val transferOrderCode: String,
    val items: List<TransferItemSnapshot>,
)

data class TransferItemSnapshot(val skuCode: String, val quantity: Int)
```

---

## 9. waves-transfer 状态机消费者

waves-transfer 也消费 `ShipmentCompleted`（**与 waves-inventory 并行消费**，组 ID 不同）：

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

## 10. TransferCompleted 事件

```kotlin
// waves-common/event/TransferCompleted.kt
class TransferCompleted(
    override val aggregateId: String,
    override val payload: TransferCompletedPayload,
) : DomainEvent<String, TransferCompletedPayload>()

data class TransferCompletedPayload(
    val transferOrderCode: String,
    val fromWarehouseCode: String,
    val toWarehouseCode: String,
    val items: List<TransferItemSnapshot>,
)
```

当前无消费者，为未来财务/审计/报表预留。

---

## 11. 模块配置

### waves-transfer（新模块）

`pom.xml`、`application.properties`（port 8087）、`WavesTransferApplication.kt`，依赖：waves-common、waves-eventing、waves-inventory-client、waves-logistics-client、spring-cloud-starter-openfeign。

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

`@EnableFeignClients(basePackages = ["cc.miaooo.waves"])`。

### waves-inventory

`pom.xml` 加 `waves-eventing` 依赖。`application.properties` 追加：

```properties
# Kafka consumer（消费 ShipmentCompleted）
spring.kafka.consumer.group-id=waves-inventory
spring.kafka.consumer.auto-offset-reset=earliest
spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer
spring.kafka.consumer.properties.spring.json.trusted.packages=cc.miaooo.waves.common.*
waves.eventing.consumer.enabled=true
```

### waves-logistics

`pom.xml` 加 `waves-eventing`（如未加）。`application.properties` 追加 producer 配置（已存在则不动）。

### waves-gateway 新增路由

```properties
spring.cloud.gateway.routes[26].id=transfer-order-service
spring.cloud.gateway.routes[26].uri=http://localhost:8087
spring.cloud.gateway.routes[26].predicates[0]=Path=/api/transfer-order/**
spring.cloud.gateway.routes[26].filters[0]=RewritePath=/api/transfer-order/(?<segment>.*), /api/transfer-order/$\{segment}

spring.cloud.gateway.routes[27].id=box-service
spring.cloud.gateway.routes[27].uri=http://localhost:8087
spring.cloud.gateway.routes[27].predicates[0]=Path=/api/box/**
spring.cloud.gateway.routes[27].filters[0]=RewritePath=/api/box/(?<segment>.*), /api/box/$\{segment}

spring.cloud.gateway.routes[28].id=multi-package-shipment-service
spring.cloud.gateway.routes[28].uri=http://localhost:8088
spring.cloud.gateway.routes[28].predicates[0]=Path=/api/multi-package-shipment/**
spring.cloud.gateway.routes[28].filters[0]=RewritePath=/api/multi-package-shipment/(?<segment>.*), /api/multi-package-shipment/$\{segment}
```

### waves-bom

注册 `waves-transfer` 与 `waves-transfer-client`（后者暂不创建，未来跨服务调用时再加）。

---

## 12. 测试

### 集成测试 `TransferE2ETest`（waves-test，8 用例）

1. **Happy path**：create → confirm → addBox → dispatch → complete MPShipment → 验证源仓 available=0、locked=0；目标仓 inTransit=0、available=qty；TransferOrder=COMPLETED。
2. **多箱分批交运**：装 2 箱 → 分两次 dispatch（每次 1 箱）→ 第一次后状态=DISPATCHING；第二次后=IN_TRANSIT。
3. **跨调拨合并交运**：建两个调拨（同目标仓）→ 各装 1 箱 → 一次 dispatch 同时交运 2 箱 → 创建一笔 MultiPackageShipment，含 2 个 box。
4. **目标仓不一致拦截**：建两个调拨（不同目标仓）→ 试图合并交运失败，错误码 `5020`。
5. **部分签收**：2 箱 → 一并交运 → 调用 complete 后 2 箱均 DELIVERED、TransferOrder=COMPLETED。
6. **CONFIRMED 取消解锁**：confirm 后取消 → 验证源仓 available 恢复、locked=0。
7. **DISPATCHING 不可取消**：装 2 箱 → 交运 1 箱 → cancel 失败，错误码 `5016`。
8. **库存不足 confirm 失败**：源仓 seed=5 → 装 10 → confirm 失败，错误码 `5004`。

### 消费者单元测试（@EmbeddedKafka）

- `waves-inventory/.../ShipmentCompletedConsumerTest` —— 发 ShipmentCompleted 事件，验证 inventory.inTransitQty ↓、availableQty ↑。
- `waves-transfer/.../TransferShipmentConsumerTest` —— 发 ShipmentCompleted 事件，验证 Box.status=DELIVERED、TransferOrder 状态推进。

### Mock 单元测试

- `waves-transfer/.../TransferOrderServiceTest` —— Mockito 验证：首次进入 COMPLETED 时发布 `TransferCompleted`。

---

## 13. 实施步骤

每步独立可编译，A→I 单 PR 落地：

| 步骤 | 范围 |
|---|---|
| **A** | waves-common：新增 `TransferStatus`、`BoxStatus` 枚举；新增 7 个错误码（5014–5020）；新增 `ShipmentCompleted` + `TransferCompleted` + 各自 payload；新增 `QtyType.IN_TRANSIT` 与 `InventoryTxType.TRANSFER_IN_TRANSIT` |
| **B** | waves-inventory：①Inventory 加 `inTransitQty`；②`InventoryService` 加 `inTransit` / `inboundFromInTransit` 原语；③扩展 `OutboundOrderService.create/confirm/cancel` 对 TRANSFER 分支（锁/从 locked 扣/解锁）；④扩展 `InboundOrderService.create/confirm` 对 TRANSFER 分支（记在途/从在途入库）；⑤`OutboundOrderItem` 加 `confirmedQuantity` 字段；⑥新增 `OutboundOrderService.confirmPartial` + 控制器 `PUT /api/outbound-order/code/{code}/confirm-partial`；⑦接入 waves-eventing + Kafka consumer 配置；⑧新增 `ShipmentCompletedConsumer`（确认对应 InboundOrder） |
| **C** | waves-inventory-client：新增 `confirmPartialOutboundOrder` 一个 Feign 接口 + DTO（其余 outbound/inbound 接口复用既有） |
| **D** | waves-logistics：新增 `MultiPackageShipment` 实体 + Service + Controller；接入 waves-eventing（如未接）；`complete()` 发布 `ShipmentCompleted` |
| **E** | waves-logistics-client：新增 `createMultiPackageShipment` Feign 接口 + DTO |
| **F** | waves-transfer（新模块）：pom、application.properties、Application、TransferOrder/Box/Item 实体、Service（confirm/dispatch/cancel 都走 outbound/inbound client）、Controller、`TransferShipmentConsumer`、`exception/GlobalExceptionHandler` |
| **G** | waves-bom：注册 waves-transfer |
| **H** | waves-gateway：新增 3 条路由 |
| **I** | waves-test：新增 `TransferE2ETest`（8 用例）+ `waves-inventory/ShipmentCompletedConsumerTest` + `waves-transfer/TransferShipmentConsumerTest` + `TransferOrderServiceTest` |

---

## 14. 关键文件清单

### 新增

- `waves-common/src/main/kotlin/cc/miaooo/waves/common/enum/{TransferStatus.kt, BoxStatus.kt}`
- `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/{ShipmentCompleted.kt, ShipmentCompletedPayload.kt, TransferCompleted.kt, TransferCompletedPayload.kt}`
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/consumer/ShipmentCompletedConsumer.kt`（确认对应 InboundOrder）
- `waves-logistics/src/main/kotlin/cc/miaooo/waves/logistics/entity/MultiPackageShipment.kt`
- `waves-logistics/src/main/kotlin/cc/miaooo/waves/logistics/service/MultiPackageShipmentService.kt`
- `waves-logistics/src/main/kotlin/cc/miaooo/waves/logistics/controller/MultiPackageShipmentController.kt`
- `waves-transfer/**`（整个新模块）
- `waves-inventory-client/.../dto/ConfirmPartialDto.kt`（DTO + Feign 方法）

### 修改

- `waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt`（7 个新错误码）
- `waves-common/.../enum/QtyType.kt`（加 `IN_TRANSIT`）
- `waves-common/.../enum/InventoryTxType.kt`（加 `TRANSFER_IN_TRANSIT`）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/entity/Inventory.kt`（加 `inTransitQty`）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/entity/OutboundOrderItem.kt`（加 `confirmedQuantity`）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/service/InventoryService.kt`（加 `inTransit` / `inboundFromInTransit`）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/service/OutboundOrderService.kt`（TRANSFER 分支：create 锁、confirm 从 locked 扣、cancel 解锁；新增 `confirmPartial`）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/service/InboundOrderService.kt`（TRANSFER 分支：create 记在途、confirm 从在途入库）
- `waves-inventory/src/main/kotlin/cc/miaooo/waves/inventory/controller/OutboundOrderController.kt`（加 `confirm-partial` 端点）
- `waves-inventory/pom.xml` + `application.properties`
- `waves-logistics/pom.xml`（如未接 eventing）+ `application.properties`
- `waves-inventory-client/.../InventoryFeignClient.kt`（加 `confirmPartialOutboundOrder`）
- `waves-logistics-client/.../LogisticsFeignClient.kt`（加 `createMultiPackageShipment`）
- `waves-bom/pom.xml`
- `waves-gateway/src/main/resources/application.properties`

---

## 15. 复用既有组件

| 组件 | 用途 |
|---|---|
| `BaseEntity`（waves-common） | 实体基类 |
| **`OutboundOrder` / `InboundOrder` 全套**（waves-inventory） | 调拨所有库存变动都通过它们驱动，写 `InventoryTransaction` 流水。**不绕过、不直接改 Inventory** |
| `InventoryService.lock / outboundFromLocked / unlock` | SALES_ORDER 已验证的锁库原语，TRANSFER 分支复用 |
| `EventPublisher` + `KafkaEventPublisher` | 异步事件发布 |
| `EventingConsumerAutoConfiguration` | waves-inventory 与 waves-transfer 各自启用 |
| `WarehouseService.findByCode` | 仓库校验（inventory 内部 + transfer 通过 client） |
| `GoodsFeignClient.listSkus` | SKU 校验 |
| `LogisticsChannelService` / `FreightCalculationService` | 运费计算（多箱货件复用） |
| `BusinessException` + `ResponseDto` | 错误/响应规范 |
| `TestClient` + `TestFixture` | 测试脚手架 |

---

## 16. 验证步骤

1. `docker compose up -d kafka`
2. `./mvnw -pl waves-common,waves-inventory,waves-inventory-client,waves-logistics,waves-logistics-client,waves-transfer -am install`
3. 启动顺序：goods (8081) → inventory (8086) → logistics (8088) → transfer (8087) → gateway (8080)
4. 旁路终端起消费者监听三个事件：
   ```bash
   docker exec waves-kafka kafka-console-consumer --bootstrap-server localhost:9092 \
     --topic ShipmentCompleted --from-beginning
   # 另一个终端
   docker exec waves-kafka kafka-console-consumer --bootstrap-server localhost:9092 \
     --topic TransferCompleted --from-beginning
   ```
5. 通过网关（8080）走 happy path：
   ```bash
   # 0. 在 WH-A seed 库存 SKU-A qty=10
   POST /api/transfer-order  {"transferOrderCode":"TO-1","fromWarehouseCode":"WH-A","toWarehouseCode":"WH-B","items":[{"skuCode":"SKU-A","quantity":10}]}
   PUT  /api/transfer-order/code/TO-1/confirm
   # 此时 WH-A.availableQty=0, lockedQty=10
   POST /api/transfer-order/code/TO-1/boxes  {"boxCode":"BOX-1","items":[{"skuCode":"SKU-A","quantity":10}]}
   POST /api/transfer-order/dispatch  {"boxCodes":["BOX-1"],"channelCode":"DHL","destinationCountry":"US","destinationZone":"北美","weight":1.5,"logisticsAttributes":[]}
   # 此时 WH-A.lockedQty=0, WH-B.inTransitQty=10
   PUT  /api/multi-package-shipment/code/MPS-xxx/complete
   # 事件 ShipmentCompleted 发出
   # WH-B.inTransitQty=0, availableQty=10
   # TransferOrder.status=COMPLETED，事件 TransferCompleted 发出
   ```
6. 单测：`./mvnw -pl waves-inventory,waves-transfer test`（消费者单测、状态推进单测）
7. 集成测试：`./mvnw -pl waves-test test -DexcludedGroups= -Dgroups=integration`

---

## 17. 不在本次范围

- **跨公司调拨**（涉及结算与税务，超出当前单组织模型）
- **多级审批流**（当前仅单级 CONFIRMED）
- **运输损耗**（默认运费无损耗；如有，通过额外的 ADJUSTMENT 单独处理）
- **运费结算**（多箱货件完成后是否触发结算应付事件？当前不触发，与现有 ShipmentService.complete 的 freight 流程保持独立；未来如需，可在 MultiPackageShipmentService.complete 中发布额外的 freight 事件）
- **反向调拨**：货物到目的仓后若需退回，必须新建一张反向调拨单
- **调拨单合并/拆分**：调拨单创建后 items 不可变，仅可拆箱
