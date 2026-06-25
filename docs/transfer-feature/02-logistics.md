# 调拨功能 · 物流服务改动（waves-logistics）

> 在 waves-logistics 新增 `MultiPackageShipment`（多箱货件）实体与服务，独立于现有单包裹 `Shipment`
> ，承担「多箱合并交运 → 签收」的物流场景。

## 依赖契约

跨服务对接的事件、错误码、Feign DTO 见 [00-contracts](./00-contracts.md)。本服务**发布**
`ShipmentCompleted` 事件。

## 改动总览

| # | 文件                                             | 改动                                         |
|---|------------------------------------------------|--------------------------------------------|
| 1 | `entity/MultiPackageShipment.kt`               | 新增                                         |
| 2 | `entity/MultiPackageShipmentBox.kt`            | 新增                                         |
| 3 | `dto/MultiPackageShipmentDto.kt`               | 新增（Create 请求 + Response）                   |
| 4 | `service/MultiPackageShipmentService.kt`       | 新增：create / findByCode / complete          |
| 5 | `controller/MultiPackageShipmentController.kt` | 新增 3 个端点                                   |
| 6 | `pom.xml` + `application.properties`           | 接入 waves-eventing（如未接） + Kafka producer 配置 |

服务端口：**8088**（waves-logistics 既有端口）。

---

## 1. 领域模型

### 1.1 `MultiPackageShipment`（多箱货件）

| 字段                                       | 类型                                     | 说明                                |
|------------------------------------------|----------------------------------------|-----------------------------------|
| `id`                                     | `Long?`                                | 主键                                |
| `shipmentCode`                           | `String`                               | 货件号（全局唯一）                         |
| `boxes`                                  | `MutableList<MultiPackageShipmentBox>` | 多箱明细                              |
| `destinationWarehouseCode`               | `String`                               | 目标仓库（驱动库存回写）                      |
| `channelCode`                            | `String`                               | 物流渠道                              |
| `trackingNo`                             | `String`                               | 跟踪号（自动生成）                         |
| `freight`                                | `BigDecimal?`                          | 运费                                |
| `status`                                 | `ShipmentStatus`                       | 复用现有枚举（CREATED → ... → COMPLETED） |
| `logisticsAttributes`                    | `MutableList<String>`                  | 物流属性                              |
| `destinationCountry` / `destinationZone` | `String`                               | 国家/区域（运费计算）                       |
| `weight`                                 | `BigDecimal?`                          | 总重                                |
| `events`                                 | `MutableList<ShipmentEvent>`           | 物流事件列表                            |

继承 `BaseEntity`。

### 1.2 `MultiPackageShipmentBox`

| 字段                  | 类型                                         | 说明     |
|---------------------|--------------------------------------------|--------|
| `id`                | `Long?`                                    | 主键     |
| `shipmentCode`      | `String`                                   | 所属货件   |
| `boxCode`           | `String`                                   | 箱号     |
| `transferOrderCode` | `String`                                   | 溯源到调拨单 |
| `items`             | `MutableList<MultiPackageShipmentBoxItem>` | 箱内明细   |

`MultiPackageShipmentBoxItem { skuCode: String, quantity: Int }`。

---

## 2. `MultiPackageShipmentService`

```kotlin
@Service
class MultiPackageShipmentService(
    private val channelService: LogisticsChannelService,
    private val freightService: FreightCalculationService,
    private val eventPublisher: EventPublisher,
) {
    private val shipments = ConcurrentHashMap<String, MultiPackageShipment>()

    fun create(req: CreateMultiPackageShipmentRequest): MultiPackageShipment {
        // ① 校验渠道存在且启用
        val channel = channelService.findByCode(req.channelCode)
            ?: throw BusinessException(CHANNEL_NOT_FOUND, "...")
        require(channel.enabled) { "渠道未启用" }

        // ② 计算运费（沿用 FreightCalculationService）
        val freight = freightService.calculate(
            channel, req.destinationCountry, req.destinationZone,
            req.weight, req.logisticsAttributes,
        )

        // ③ 生成 trackingNo
        val trackingNo = generateTrackingNo(channel)

        // ④ 持久化
        val shipment = MultiPackageShipment(
            shipmentCode = req.shipmentCode,
            destinationWarehouseCode = req.destinationWarehouseCode,
            channelCode = req.channelCode,
            trackingNo = trackingNo,
            freight = freight,
            status = ShipmentStatus.CREATED,
            logisticsAttributes = req.logisticsAttributes.toMutableList(),
            destinationCountry = req.destinationCountry,
            destinationZone = req.destinationZone,
            weight = req.weight,
            boxes = req.boxes.map { it.toEntity() }.toMutableList(),
        )
        shipments[shipment.shipmentCode] = shipment
        return shipment
    }

    fun findByCode(code: String): MultiPackageShipment? = shipments[code]

    fun complete(code: String): MultiPackageShipment {
        val s = findByCode(code) ?: throw BusinessException(SHIPMENT_NOT_FOUND, "...")
        require(s.status == ShipmentStatus.CREATED) { "货件状态不允许签收" }
        s.status = ShipmentStatus.COMPLETED

        // 发布 ShipmentCompleted 事件
        eventPublisher.publish(
            ShipmentCompleted(
                aggregateId = s.shipmentCode,
                payload = ShipmentCompletedPayload(
                    shipmentCode = s.shipmentCode,
                    destinationWarehouseCode = s.destinationWarehouseCode,
                    boxes = s.boxes.map {
                        ShipmentBoxPayload(
                            boxCode = it.boxCode,
                            transferOrderCode = it.transferOrderCode,
                            items = it.items.map { item ->
                                TransferItemSnapshot(item.skuCode, item.quantity)
                            },
                        )
                    },
                ),
            ),
        )
        return s
    }
}
```

### 跟踪号生成

沿用既有 Shipment 的 trackingNo 生成规则（如有），否则用 `channel.code + "-" + 时间戳 + 后缀`。

---

## 3. REST API

```
POST   /api/multi-package-shipment                       创建多箱货件
GET    /api/multi-package-shipment/code/{code}           查询
PUT    /api/multi-package-shipment/code/{code}/complete  货件签收
```

### 3.1 创建请求

```json
{
  "shipmentCode": "MPS-001",
  "destinationWarehouseCode": "WH-B",
  "channelCode": "DHL",
  "destinationCountry": "US",
  "destinationZone": "北美",
  "weight": 1.5,
  "logisticsAttributes": [],
  "boxes": [
    {
      "boxCode": "BOX-1",
      "transferOrderCode": "TO-1",
      "items": [
        {
          "skuCode": "SKU-A",
          "quantity": 10
        }
      ]
    }
  ]
}
```

响应：返回 `MultiPackageShipmentClientResponse { shipmentCode, trackingNo }`。

### 3.2 签收

`PUT /api/multi-package-shipment/code/{code}/complete` → 触发 `ShipmentCompleted` 事件。

---

## 4. 复用既有组件

| 组件                                    | 用途                                      |
|---------------------------------------|-----------------------------------------|
| `LogisticsChannelService.findByCode`  | 渠道校验                                    |
| `FreightCalculationService.calculate` | 运费计算                                    |
| `ShipmentStatus` 枚举                   | 状态机（CREATED → IN_TRANSIT → COMPLETED 等） |
| `ShipmentEvent`                       | 物流事件记录（可选，本次范围只用到 CREATED/COMPLETED）    |

> **不动现有 `Shipment` 实体与服务**——它服务于 waves-order 的单包裹销售物流。多箱货件是独立链路。

---

## 5. 模块配置

### `pom.xml`

如未引入 waves-eventing：

```xml

<dependency>
  <groupId>cc.miaooo</groupId>
  <artifactId>waves-eventing</artifactId>
  <version>0.0.1-SNAPSHOT</version>
</dependency>
```

### `application.properties`

追加 Kafka producer 配置（本服务发布事件，不消费）：

```properties
spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer
spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer
```

> 若 waves-logistics 现有 Shipment 流程已发布 ShipmentFreightSettlementRequested
> 等事件（见既有结算集成），producer 配置已存在，无需重复添加。

---

## 6. 测试

### 6.1 单元测试 `MultiPackageShipmentServiceTest`

Mockito 验证：

- `create` 调用了 `FreightCalculationService.calculate`、生成了 `trackingNo`、持久化
- `complete` 把 status 设为 COMPLETED，**调用 `eventPublisher.publish(ShipmentCompleted(...))` 一次**
- payload 中的 `boxes[*].items` 与请求一致

### 6.2 集成测试

由 [03-transfer §9](./03-transfer.md#9-测试) 的 `TransferE2ETest` 端到端覆盖（在 happy path 中调用
`complete`，下游会触发库存/调拨状态推进）。

---

## 7. 验收

- [ ] 创建货件：返回 `shipmentCode + trackingNo`，运费由 `FreightCalculationService` 计算填充
- [ ] 渠道不存在/未启用 → 抛业务异常
- [ ] 签收后 `ShipmentCompleted` 事件发布到 Kafka，payload 完整（含 boxes + items +
  destinationWarehouseCode）
- [ ] 现有 `Shipment`（单包裹）链路不回归
