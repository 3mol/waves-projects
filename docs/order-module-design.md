# 订单模块（waves-order）设计文档

## Context

改造现有订单模块为完整的销售订单服务（port 8082），支持销售订单、履约单、包裹管理。订单可拆分为多个履约单（按仓库/批次），履约单产生包裹（1:N），包裹交接物流运单发货。

**模块边界**：
```
waves-order（订单服务）
  ├── 销售订单 SalesOrder    — 客户买了什么
  ├── 履约单 FulfillmentOrder — 拆分发货（指定仓库，锁定库存）
  └── 包裹 Package           — 物理包裹（打包→交接物流）
```

**库存锁定时机**：创建履约单时在库存模块创建出库单（sourceType=SALES_ORDER），出库单创建即锁定库存。销售订单确认仅表示业务确认。

**跨模块联动**：
```
waves-goods                    waves-inventory              waves-logistics
    │                              │                            │
    │ 校验SKU存在性                 │ 出库单驱动锁定/出库          │ 创建运单
    │◄────────── 订单服务 ──────►│◄─────── 订单服务 ───────►│
                                   │ 创建出库单→锁定
                                   │ 确认出库单→扣减
                                   │ 取消出库单→释放
```

---

## 实体设计

### SalesOrder（销售订单）

| 字段 | 类型 | 说明 |
|------|------|------|
| salesOrderCode | String | 销售订单编码，全局唯一 |
| platformOrderNo | String | 平台订单号 |
| salesPlatform | String | 销售平台（AMAZON/SHOPIFY/等） |
| status | SalesOrderStatus | 订单状态 |
| totalAmount | BigDecimal | 总金额 |
| items | MutableList\<SalesOrderItem\> | 订单项列表 |

### SalesOrderItem（订单项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| goodsId | Long? | 关联平台上架商品ID |
| quantity | Int | 数量 |
| unitPrice | BigDecimal | 单价 |

### SalesOrderStatus 枚举

```
PENDING → CONFIRMED → FULFILLING → SHIPPED → COMPLETED
                                              ↓
                                         CANCELLED
```

| 值 | 说明 |
|----|------|
| PENDING | 待确认 |
| CONFIRMED | 已确认，等待履约 |
| FULFILLING | 履约中（至少有一个履约单） |
| SHIPPED | 全部履约单已发货 |
| COMPLETED | 已完成 |
| CANCELLED | 已取消 |

### FulfillmentOrder（履约单）

| 字段 | 类型 | 说明 |
|------|------|------|
| fulfillmentOrderCode | String | 履约单编码，全局唯一 |
| salesOrderCode | String | 关联销售订单编码 |
| warehouseCode | String | 发货仓库编码 |
| outboundOrderCode | String? | 关联出库单编码（库存模块创建出库单后回填） |
| status | FulfillmentStatus | 履约状态 |
| items | MutableList\<FulfillmentItem\> | 履约项列表 |
| packages | MutableList\<Package\> | 包裹列表 |

### FulfillmentItem（履约项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| quantity | Int | 履约数量 |

### FulfillmentStatus 枚举

```
PENDING → PICKING → PACKED → SHIPPED
                    ↓
              CANCELLED
```

| 值 | 说明 |
|----|------|
| PENDING | 已创建，库存已锁定 |
| PICKING | 拣货中 |
| PACKED | 已打包（所有包裹已打包） |
| SHIPPED | 已发货（所有包裹已交接） |
| CANCELLED | 已取消，库存已释放 |

### Package（包裹）

| 字段 | 类型 | 说明 |
|------|------|------|
| packageCode | String | 包裹编码，全局唯一 |
| fulfillmentOrderCode | String | 关联履约单编码 |
| weight | BigDecimal? | 重量（kg） |
| shipmentCode | String? | 关联运单编码（物流模块创建运单后回填） |
| status | PackageStatus | 包裹状态 |
| items | MutableList\<PackageItem\> | 包裹项列表 |

### PackageItem（包裹项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| quantity | Int | 数量 |

### PackageStatus 枚举

```
CREATED → PACKED → HANDED_OVER
```

| 值 | 说明 |
|----|------|
| CREATED | 已创建 |
| PACKED | 已打包（称重、贴标） |
| HANDED_OVER | 已交接物流 |

---

## API 设计

### 销售订单 `/api/sales-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/sales-order` | 创建销售订单（校验SKU） |
| GET | `/api/sales-order/code/{salesOrderCode}` | 查询订单详情（含items、履约单列表） |
| GET | `/api/sales-order` | 列出所有订单 |
| GET | `/api/sales-order/code/{salesOrderCode}` | 按编码查询 |
| PUT | `/api/sales-order/code/{salesOrderCode}/confirm` | 确认订单（PENDING→CONFIRMED） |
| PUT | `/api/sales-order/code/{salesOrderCode}/cancel` | 取消订单（释放所有已锁定库存） |

### 履约单 `/api/fulfillment-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/fulfillment-order` | 创建履约单（指定仓库+items，调用库存锁定） |
| GET | `/api/fulfillment-order/code/{fulfillmentOrderCode}` | 查询履约单详情（含items、包裹列表） |
| GET | `/api/fulfillment-order` | 列出所有履约单 |
| GET | `/api/fulfillment-order/by-order/{salesOrderCode}` | 按销售订单查询 |
| PUT | `/api/fulfillment-order/code/{fulfillmentOrderCode}/pick` | 开始拣货（PENDING→PICKING） |
| PUT | `/api/fulfillment-order/code/{fulfillmentOrderCode}/cancel` | 取消履约单（解锁库存） |

### 包裹 `/api/package`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/package` | 创建包裹（指定履约单+items） |
| GET | `/api/package/code/{packageCode}` | 查询包裹详情 |
| GET | `/api/package` | 列出所有包裹 |
| GET | `/api/package/by-fulfillment/{fulfillmentOrderCode}` | 按履约单查询包裹 |
| PUT | `/api/package/code/{packageCode}/weigh` | 更新包裹重量 |
| PUT | `/api/package/code/{packageCode}/pack` | 确认打包（CREATED→PACKED） |
| PUT | `/api/package/code/{packageCode}/handover` | 交接物流（PACKED→HANDED_OVER，调库存出库+调物流创建运单） |

---

## 核心业务逻辑

### 创建销售订单
1. salesOrderCode 全局唯一
2. 每个 skuCode 通过 GoodsClient 调用 goods 服务校验存在性
3. 计算 totalAmount = Σ(item.quantity × item.unitPrice)
4. 状态初始化为 PENDING

### 确认销售订单
1. 仅 PENDING 可确认
2. 状态变更为 CONFIRMED
3. 不涉及库存操作（库存锁定在创建履约单时）

### 取消销售订单
1. PENDING / CONFIRMED 可取消（FULFILLING 需先取消所有履约单）
2. 状态变更为 CANCELLED
3. 自动取消所有未发货的履约单（释放已锁定库存）

### 创建履约单
1. fulfillmentOrderCode 全局唯一
2. salesOrderCode 必须是 CONFIRMED 或 FULFILLING 状态的销售订单
3. warehouseCode 通过 InventoryClient 校验仓库存在性
4. 每个 skuCode 的累计履约量不能超过销售订单对应 item 的 quantity
5. 调用库存模块创建出库单：`POST /api/outbound-order`（sourceType=SALES_ORDER），创建即锁定库存（available→locked）
6. 记录出库单编码（outboundOrderCode）到履约单，用于后续确认/取消
7. 状态初始化为 PENDING
8. 销售订单状态更新为 FULFILLING

### 取消履约单
1. 仅 PENDING / PICKING 可取消（PACKED 后不可取消）
2. 调用库存模块取消出库单：`PUT /api/outbound-order/code/{outboundOrderCode}/cancel`，释放已锁定库存（locked→available）
3. 状态变更为 CANCELLED
4. 检查销售订单是否还有未取消的履约单，无则回退为 CONFIRMED

### 创建包裹
1. packageCode 全局唯一
2. fulfillmentOrderCode 必须是 PENDING / PICKING 状态的履约单
3. 每个 skuCode 的累计包裹数量不能超过履约单对应 item 的 quantity
4. 状态初始化为 CREATED

### 确认打包
1. 仅 CREATED 可操作
2. 状态变更为 PACKED
3. 当履约单下所有包裹都 PACKED → 履约单状态更新为 PACKED

### 交接物流
1. 仅 PACKED 可操作
2. 调用物流模块创建运单：`POST /api/shipment`（传入 packageCode、渠道、物流属性等）
3. 回填 shipmentCode 到包裹
4. 状态变更为 HANDED_OVER
5. 当履约单下所有包裹都 HANDED_OVER：
   - 调用库存模块确认出库单：`PUT /api/outbound-order/code/{outboundOrderCode}/confirm`（扣减 lockedQty）
   - 履约单状态更新为 SHIPPED
6. 当销售订单下所有履约单都 SHIPPED → 销售订单状态更新为 SHIPPED

---

## 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 2001 | SALES_ORDER_NOT_FOUND | 销售订单不存在 |
| 2002 | SALES_ORDER_CODE_DUPLICATE | 销售订单编码重复 |
| 2003 | SALES_ORDER_STATUS_INVALID | 销售订单状态不允许此操作 |
| 2004 | FULFILLMENT_NOT_FOUND | 履约单不存在 |
| 2005 | FULFILLMENT_CODE_DUPLICATE | 履约单编码重复 |
| 2006 | FULFILLMENT_STATUS_INVALID | 履约单状态不允许此操作 |
| 2007 | PACKAGE_NOT_FOUND | 包裹不存在 |
| 2008 | PACKAGE_CODE_DUPLICATE | 包裹编码重复 |
| 2009 | FULFILLMENT_QTY_EXCEED | 履约数量超过订单数量 |
| 2010 | PACKAGE_QTY_EXCEED | 包裹数量超过履约数量 |

---

## 文件结构

```
waves-order/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/order/
    │   ├── WavesOrderApplication.kt
    │   ├── entity/
    │   │   ├── SalesOrder.kt              # + SalesOrderItem
    │   │   ├── FulfillmentOrder.kt        # + FulfillmentItem
    │   │   └── Package.kt                # + PackageItem
    │   ├── dto/
    │   │   ├── SalesOrderDto.kt
    │   │   ├── FulfillmentOrderDto.kt
    │   │   └── PackageDto.kt
    │   ├── service/
    │   │   ├── SalesOrderService.kt
    │   │   ├── FulfillmentOrderService.kt
    │   │   ├── PackageService.kt
    │   │   ├── GoodsClient.kt            # RestTemplate 调用 goods 服务
    │   │   ├── InventoryClient.kt        # RestTemplate 调用库存服务
    │   │   └── LogisticsClient.kt        # RestTemplate 调用物流服务
    │   ├── controller/
    │   │   ├── SalesOrderController.kt
    │   │   ├── FulfillmentOrderController.kt
    │   │   └── PackageController.kt
    │   └── exception/
    │       └── GlobalExceptionHandler.kt
    └── resources/
        └── application.properties
```

---

## 配置

### application.properties
```properties
server.port=8082
spring.application.name=waves-order
goods.service.url=http://localhost:8081
inventory.service.url=http://localhost:8086
logistics.service.url=http://localhost:8088
```

### pom.xml 依赖
- waves-common
- spring-boot-starter-web
- spring-boot-starter-validation
- kotlin + jackson-module-kotlin

### Gateway 路由更新
```
/api/sales-order/**        → 8082
/api/fulfillment-order/**  → 8082
/api/package/**            → 8082
```

> 原有 `/api/orders/**` 路由替换为新路由

---

## 示例流程

```bash
# 1. 创建销售订单
curl -X POST http://localhost:8082/api/sales-order \
  -H "Content-Type: application/json" \
  -d '{
    "salesOrderCode":"SO-20260610-001",
    "platformOrderNo":"AMZ-405-1234567",
    "salesPlatform":"AMAZON",
    "items":[
      {"skuCode":"IP15-BLK-128","quantity":2,"unitPrice":5999},
      {"skuCode":"AIRPODS-PRO-WHT","quantity":1,"unitPrice":1899}
    ]
  }'

# 2. 确认销售订单
curl -X PUT http://localhost:8082/api/sales-order/1/confirm

# 3. 创建履约单（从深圳仓发货，创建出库单→锁定库存）
curl -X POST http://localhost:8082/api/fulfillment-order \
  -H "Content-Type: application/json" \
  -d '{
    "fulfillmentOrderCode":"FO-20260610-001",
    "salesOrderCode":"SO-20260610-001",
    "warehouseCode":"WH-SZ-01",
    "items":[
      {"skuCode":"IP15-BLK-128","quantity":2},
      {"skuCode":"AIRPODS-PRO-WHT","quantity":1}
    ]
  }'
# 内部自动调用库存模块创建出库单（sourceType=SALES_ORDER），锁定库存 available→locked

# 4. 开始拣货
curl -X PUT http://localhost:8082/api/fulfillment-order/1/pick

# 5. 创建包裹（一个履约单拆成两个包裹）
curl -X POST http://localhost:8082/api/package \
  -H "Content-Type: application/json" \
  -d '{
    "packageCode":"PKG-20260610-001",
    "fulfillmentOrderCode":"FO-20260610-001",
    "items":[{"skuCode":"IP15-BLK-128","quantity":2}]
  }'

curl -X POST http://localhost:8082/api/package \
  -H "Content-Type: application/json" \
  -d '{
    "packageCode":"PKG-20260610-002",
    "fulfillmentOrderCode":"FO-20260610-001",
    "items":[{"skuCode":"AIRPODS-PRO-WHT","quantity":1}]
  }'

# 6. 称重
curl -X PUT http://localhost:8082/api/package/1/weigh \
  -H "Content-Type: application/json" \
  -d '{"weight":0.35}'

curl -X PUT http://localhost:8082/api/package/2/weigh \
  -H "Content-Type: application/json" \
  -d '{"weight":0.06}'

# 7. 打包
curl -X PUT http://localhost:8082/api/package/1/pack
curl -X PUT http://localhost:8082/api/package/2/pack

# 8. 交接物流（调库存出库 + 调物流创建运单）
curl -X PUT http://localhost:8082/api/package/1/handover \
  -H "Content-Type: application/json" \
  -d '{"channelCode":"YTO-INTL","destinationCountry":"US","destinationZone":"北美","logisticsAttributes":["带电"]}'

curl -X PUT http://localhost:8082/api/package/2/handover \
  -H "Content-Type: application/json" \
  -d '{"channelCode":"YTO-INTL","destinationCountry":"US","destinationZone":"北美","logisticsAttributes":["普货"]}'

# 9. 查看销售订单状态（应为 SHIPPED）
curl http://localhost:8082/api/sales-order/1

# 10. 查看履约单详情（含包裹列表）
curl http://localhost:8082/api/fulfillment-order/1

# 11. 取消场景
curl -X POST http://localhost:8082/api/sales-order \
  -H "Content-Type: application/json" \
  -d '{
    "salesOrderCode":"SO-20260610-002",
    "platformOrderNo":"AMZ-405-9999999",
    "salesPlatform":"AMAZON",
    "items":[{"skuCode":"IP15-BLK-128","quantity":1,"unitPrice":5999}]
  }'

curl -X PUT http://localhost:8082/api/sales-order/2/confirm

curl -X POST http://localhost:8082/api/fulfillment-order \
  -H "Content-Type: application/json" \
  -d '{
    "fulfillmentOrderCode":"FO-20260610-002",
    "salesOrderCode":"SO-20260610-002",
    "warehouseCode":"WH-SZ-01",
    "items":[{"skuCode":"IP15-BLK-128","quantity":1}]
  }'

# 取消履约单（解锁库存）
curl -X PUT http://localhost:8082/api/fulfillment-order/2/cancel

# 取消销售订单
curl -X PUT http://localhost:8082/api/sales-order/2/cancel
```

---

## 实施步骤

1. waves-common 新增枚举（SalesOrderStatus, FulfillmentStatus, PackageStatus）+ 错误码 2001-2010（替换原有）
2. 清理现有 waves-order 模块（删除旧 Order 相关代码）
3. 创建实体：SalesOrder+Item, FulfillmentOrder+Item, Package+Item
4. 创建 GoodsClient、InventoryClient、LogisticsClient
5. 创建所有 DTO
6. 创建 Service：SalesOrderService、FulfillmentOrderService、PackageService
7. 创建所有 Controller + GlobalExceptionHandler
8. 更新 Gateway 路由（替换 /api/orders/** 为新路由）
9. 编写测试脚本验证
