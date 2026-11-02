# 调拨功能 · 公共契约

> 所有跨服务对接的契约集中在这里：事件、错误码、枚举、Feign DTO。
>
三个实现文档（[01-inventory](./01-inventory.md)、[02-logistics](./02-logistics.md)、[03-transfer](./03-transfer.md)
）都依赖本契约。

## 改动总览

| 类型       | 位置                                                | 改动                                                                  |
|----------|---------------------------------------------------|---------------------------------------------------------------------|
| 新增枚举     | `waves-common/.../enum/`                          | `TransferStatus`、`BoxStatus`                                        |
| 扩展枚举     | `waves-common/.../enum/`                          | `QtyType.IN_TRANSIT`、`InventoryTxType.TRANSFER_IN_TRANSIT`          |
| 复用枚举     | `waves-common/.../enum/`                          | `OutboundSourceType.TRANSFER`、`InboundSourceType.TRANSFER`（**已存在**） |
| 新增事件     | `waves-common/.../event/`                         | `ShipmentCompleted`、`TransferCompleted`（含 payload）                  |
| 错误码      | `waves-common/.../exception/BusinessException.kt` | 5014–5020 共 7 个                                                     |
| Feign 接口 | `waves-inventory-client`、`waves-logistics-client` | 见 §3                                                                |

---

## 1. 枚举

### 1.1 新增

```kotlin
// waves-common/src/main/kotlin/cc/miaooo/waves/common/enum/TransferStatus.kt
enum class TransferStatus { DRAFT, CONFIRMED, DISPATCHING, IN_TRANSIT, COMPLETED, CANCELLED }

// waves-common/src/main/kotlin/cc/miaooo/waves/common/enum/BoxStatus.kt
enum class BoxStatus { CREATED, DISPATCHED, DELIVERED }
```

### 1.2 扩展

```kotlin
// QtyType：加 IN_TRANSIT
enum class QtyType { AVAILABLE, LOCKED, IN_TRANSIT, UNAVAILABLE }

// InventoryTxType：加 TRANSFER_IN_TRANSIT（与既有 TRANSFER_IN / TRANSFER_OUT 并列）
enum class InventoryTxType {
    ORDER_LOCK, ORDER_UNLOCK, ORDER_OUTBOUND,
    PURCHASE_INBOUND, RETURN_INBOUND,
    TRANSFER_IN, TRANSFER_OUT, TRANSFER_IN_TRANSIT,  // 新增 IN_TRANSIT
    ADJUSTMENT,
}
```

### 1.3 复用（不动）

`OutboundSourceType.TRANSFER` 与 `InboundSourceType.TRANSFER` 已存在，本次实现需让出/入库单的
TRANSFER 分支真正生效（详见 [01-inventory](./01-inventory.md)）。

---

## 2. 错误码

在 `waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt` 复用库存码段
5014–5020：

| 码    | 常量                              | 含义          |
|------|---------------------------------|-------------|
| 5014 | `TRANSFER_NOT_FOUND`            | 调拨单不存在      |
| 5015 | `TRANSFER_CODE_DUPLICATE`       | 调拨单编码重复     |
| 5016 | `TRANSFER_STATUS_INVALID`       | 当前状态不允许此操作  |
| 5017 | `TRANSFER_SAME_WAREHOUSE`       | 源仓与目标仓相同    |
| 5018 | `BOX_NOT_FOUND`                 | 箱子不存在       |
| 5019 | `BOX_CODE_DUPLICATE`            | 箱号重复        |
| 5020 | `DISPATCH_DESTINATION_MISMATCH` | 交运时箱的目标仓不一致 |

---

## 3. Feign 契约

### 3.1 waves-inventory-client

**复用现有方法**（无需新增，调拨直接调）：

```kotlin
fun createOutboundOrder(req: CreateOutboundOrderRequest): ResponseDto<OutboundOrderResponse>
fun cancelOutboundOrder(code: String): ResponseDto<Unit>
fun createInboundOrder(req: CreateInboundOrderRequest): ResponseDto<InboundOrderResponse>
fun confirmInboundOrder(code: String): ResponseDto<InboundOrderResponse>
```

**新增方法**（支持一单分批交运的部分确认）：

```kotlin
@PutMapping("/api/outbound-order/code/{code}/confirm-partial")
fun confirmPartialOutboundOrder(
    @PathVariable("code") code: String,
    @RequestBody req: ConfirmPartialRequest,
): ResponseDto<Unit>
```

```kotlin
// clients/inventory-client/.../dto/ConfirmPartialDto.kt
data class ConfirmPartialRequest(val items: List<SkuQty>)

data class SkuQty(val skuCode: String, val quantity: Int)
```

### 3.2 waves-logistics-client

**新增方法**：

```kotlin
@PostMapping("/api/multi-package-shipment")
fun createMultiPackageShipment(
    @RequestBody req: CreateMultiPackageShipmentRequest,
): ResponseDto<MultiPackageShipmentClientResponse>
```

```kotlin
// clients/logistics-client/.../dto/MultiPackageShipmentClientDto.kt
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
    val items: List<SkuQty>,  // 复用 §3.1 的 SkuQty；若跨模块复制，名称保持一致
)

data class MultiPackageShipmentClientResponse(
    val shipmentCode: String,
    val trackingNo: String,
)
```

> `SkuQty` 在 inventory-client 与 logistics-client 都要用，可考虑提到 waves-common 的 `dto`
> 包，避免重复定义。两种做法都行，二选一在实现时统一。

---

## 4. 事件

### 4.1 ShipmentCompleted

```kotlin
// waves-common/src/main/kotlin/cc/miaooo/waves/common/event/ShipmentCompleted.kt
class ShipmentCompleted(
    override val aggregateId: String,
    override val payload: ShipmentCompletedPayload,
) : DomainEvent<String, ShipmentCompletedPayload>()
```

```kotlin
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
```

| 维度          | 值                                                                                                                  |
|-------------|--------------------------------------------------------------------------------------------------------------------|
| 发布方         | waves-logistics（`MultiPackageShipmentService.complete`）                                                            |
| 订阅方         | waves-inventory（`groupId=waves-inventory`，确认目标 InboundOrder）<br>waves-transfer（`groupId=waves-transfer`，更新 Box 状态） |
| Kafka topic | `ShipmentCompleted`（沿用 `event::class.simpleName` 约定）                                                               |
| message key | `payload.shipmentCode`                                                                                             |

### 4.2 TransferCompleted

```kotlin
// waves-common/src/main/kotlin/cc/miaooo/waves/common/event/TransferCompleted.kt
class TransferCompleted(
    override val aggregateId: String,
    override val payload: TransferCompletedPayload,
) : DomainEvent<String, TransferCompletedPayload>()
```

```kotlin
data class TransferCompletedPayload(
    val transferOrderCode: String,
    val fromWarehouseCode: String,
    val toWarehouseCode: String,
    val items: List<TransferItemSnapshot>,
)
```

| 维度          | 值                                                |
|-------------|--------------------------------------------------|
| 发布方         | waves-transfer（`refreshStatus` 首次进入 COMPLETED 时） |
| 订阅方         | 当前无（为未来财务/审计/报表预留）                               |
| Kafka topic | `TransferCompleted`                              |
| message key | `payload.transferOrderCode`                      |

### 4.3 TransferItemSnapshot（共享）

```kotlin
// waves-common/src/main/kotlin/cc/miaooo/waves/common/event/TransferItemSnapshot.kt
data class TransferItemSnapshot(val skuCode: String, val quantity: Int)
```

被 `ShipmentBoxPayload.items` 和 `TransferCompletedPayload.items` 共用。

---

## 5. 实施顺序建议

1. **本契约先落地**（A 步）：枚举、错误码、事件类、Feign DTO 全在 waves-common 与 *-client
   模块，与业务逻辑解耦，可独立编译。
2. 然后并行实现 [01-inventory](./01-inventory.md)、[02-logistics](./02-logistics.md)。
3. 最后实现 [03-transfer](./03-transfer.md)（依赖前两者已就绪）。
4. 最后补 [waves-test 集成测试](./03-transfer.md#9-测试)。
