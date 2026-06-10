# 库存中心模块（waves-inventory）设计文档

## Context

新建独立微服务 waves-inventory（port 8086），支持仓库管理、SKU 库存（可用/待发/不可用）、入库单、出库单、库存流水。作为所有库存操作的枢纽，被采购、订单等模块通过 REST 调用。

---

## 库存数量模型

每个 SKU 在每个仓库中维护三种库存类型：

| 类型 | 字段 | 说明 | 变化场景 |
|------|------|------|----------|
| 可用库存 | availableQty | 可分配给新订单 | 入库增加、锁定减少、解锁恢复 |
| 待发库存 | lockedQty | 已分配订单，等待发货 | 锁定时增加、出库时扣减、取消时释放 |
| 不可用库存 | unavailableQty | 损坏/过期/质检中 | 盘点调整、质检转储 |

**总量** = availableQty + lockedQty + unavailableQty

---

## 实体设计

### Warehouse（仓库）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 仓库编码，全局唯一 |
| name | String | 仓库名称 |
| address | String | 仓库地址 |
| type | WarehouseType | 仓库类型 |
| status | Int | 1=启用, 0=停用 |

### WarehouseType 枚举

| 值 | 说明 |
|----|------|
| SELF_OWNED | 自有仓 |
| THIRD_PARTY | 第三方仓 |
| OVERSEAS | 海外仓 |
| RETURN | 退货仓 |

### Inventory（库存记录）

| 字段 | 类型 | 说明 |
|------|------|------|
| warehouseCode | String | 仓库编码 |
| skuCode | String | SKU编码 |
| availableQty | Int | 可用库存 |
| lockedQty | Int | 待发库存（已锁定） |
| unavailableQty | Int | 不可用库存 |

> 联合唯一键：(warehouseCode, skuCode)

### InventoryTransaction（库存流水，不可变）

| 字段 | 类型 | 说明 |
|------|------|------|
| id | Long | 自增ID |
| warehouseCode | String | 仓库编码 |
| skuCode | String | SKU编码 |
| txType | InventoryTxType | 事务类型 |
| qtyType | InventoryQtyType | 影响的库存类型 |
| quantity | Int | 变动数量（正=增加，负=减少） |
| balanceBefore | Int | 变动前该类型的余额 |
| balanceAfter | Int | 变动后该类型的余额 |
| referenceCode | String | 关联单据编码（采购单号/订单号/入库单号等） |
| referenceType | String | 关联单据类型（PURCHASE_ORDER/SALES_ORDER/INBOUND_ORDER/OUTBOUND_ORDER/ADJUSTMENT） |

### InventoryTxType 枚举

| 值 | 说明 |
|----|------|
| PURCHASE_INBOUND | 采购入库 |
| ORDER_LOCK | 订单锁定 |
| ORDER_UNLOCK | 订单释放 |
| ORDER_OUTBOUND | 订单出库 |
| RETURN_INBOUND | 退货入库 |
| TRANSFER_IN | 调拨入 |
| TRANSFER_OUT | 调拨出 |
| ADJUSTMENT | 盘点调整 |
| QUALITY_HOLD | 质检冻结（可用→不可用） |
| QUALITY_RELEASE | 质检释放（不可用→可用） |

### InventoryQtyType 枚举

| 值 | 说明 |
|----|------|
| AVAILABLE | 可用库存 |
| LOCKED | 待发库存 |
| UNAVAILABLE | 不可用库存 |

### InboundOrder（入库单）

| 字段 | 类型 | 说明 |
|------|------|------|
| inboundOrderCode | String | 入库单编码，全局唯一 |
| warehouseCode | String | 目标仓库 |
| sourceType | InboundSourceType | 来源类型 |
| sourceCode | String | 来源单据编码 |
| status | InboundOrderStatus | 入库单状态 |
| items | MutableList\<InboundOrderItem\> | 入库项列表 |

### InboundOrderItem（入库项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| quantity | Int | 入库数量 |

### InboundSourceType 枚举

| 值 | 说明 |
|----|------|
| PURCHASE_RECEIVE | 采购收货 |
| RETURN_RECEIVE | 退货入库 |
| TRANSFER | 调拨入库 |
| MANUAL | 手动入库 |

### InboundOrderStatus 枚举

```
PROCESSING → CONFIRMED
```

> PROCESSING：仓库处理中，待确认入库

### OutboundOrder（出库单）

| 字段 | 类型 | 说明 |
|------|------|------|
| outboundOrderCode | String | 出库单编码，全局唯一 |
| warehouseCode | String | 来源仓库 |
| sourceType | OutboundSourceType | 来源类型 |
| sourceCode | String | 来源单据编码 |
| status | OutboundOrderStatus | 出库单状态 |
| items | MutableList\<OutboundOrderItem\> | 出库项列表 |

### OutboundOrderItem（出库项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| quantity | Int | 出库数量 |

### OutboundSourceType 枚举

| 值 | 说明 |
|----|------|
| SALES_ORDER | 销售订单出库 |
| PURCHASE_RETURN | 采购退货出库 |
| TRANSFER | 调拨出库 |
| MANUAL | 手动出库 |

### OutboundOrderStatus 枚举

```
PROCESSING → CONFIRMED
  ↓
CANCELLED
```

> - SALES_ORDER 类型：创建即锁定库存（available→locked），PROCESSING 表示仓库处理中、库存已锁定；确认时扣减 locked，取消时释放（locked→available）
> - 其他类型（PURCHASE_RETURN/MANUAL/TRANSFER）：PROCESSING 表示仓库处理中，确认时扣减 available

---

## API 设计

### 仓库 `/api/warehouse`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/warehouse` | 创建仓库 |
| PUT | `/api/warehouse/code/{warehouseCode}` | 更新仓库 |
| GET | `/api/warehouse/code/{warehouseCode}` | 查询仓库 |
| GET | `/api/warehouse` | 列出所有仓库 |
| GET | `/api/warehouse/code/{code}` | 按code查询 |

### 库存查询 `/api/inventory`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/inventory` | 查询所有库存 |
| GET | `/api/inventory/{warehouseCode}/{skuCode}` | 查询指定仓库+SKU的库存 |
| GET | `/api/inventory/by-warehouse/{warehouseCode}` | 按仓库查询库存列表 |
| GET | `/api/inventory/by-sku/{skuCode}` | 按SKU查询各仓库库存 |

### 库存操作 `/api/inventory`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/inventory/quality-hold` | 质检冻结（可用→不可用） |
| POST | `/api/inventory/quality-release` | 质检释放（不可用→可用） |
| POST | `/api/inventory/adjustment` | 盘点调整 |

### 库存流水 `/api/inventory/transaction`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/inventory/transaction` | 查询所有流水（支持 ?warehouseCode=&skuCode= 筛选） |

### 入库单 `/api/inbound-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/inbound-order` | 创建入库单 |
| GET | `/api/inbound-order/code/{inboundOrderCode}` | 查询入库单详情 |
| GET | `/api/inbound-order` | 列出所有入库单 |
| PUT | `/api/inbound-order/code/{inboundOrderCode}/confirm` | 确认入库（增加库存 + 记录流水） |

### 出库单 `/api/outbound-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/outbound-order` | 创建出库单 |
| GET | `/api/outbound-order/code/{outboundOrderCode}` | 查询出库单详情 |
| GET | `/api/outbound-order` | 列出所有出库单 |
| GET | `/api/outbound-order/code/{outboundOrderCode}` | 按编码查询出库单 |
| PUT | `/api/outbound-order/code/{outboundOrderCode}/confirm` | 确认出库（扣减库存 + 记录流水） |
| PUT | `/api/outbound-order/code/{outboundOrderCode}/cancel` | 取消出库单（仅PROCESSING可取消，释放已锁定库存） |

---

## 核心业务逻辑

### 库存操作与数量变化

| 操作 | 数量变化 | 约束 |
|------|----------|------|
| 出库单创建（订单） | availableQty -= N, lockedQty += N | availableQty >= N |
| 出库单确认（订单） | lockedQty -= N | lockedQty >= N |
| 出库单取消（订单） | lockedQty -= N, availableQty += N | lockedQty >= N |
| 入库（采购收货） | availableQty += N | — |
| 入库（退货/手动） | availableQty += N | — |
| 出库（采购退货） | availableQty -= N | availableQty >= N |
| 质检冻结 | availableQty -= N, unavailableQty += N | availableQty >= N |
| 质检释放 | unavailableQty -= N, availableQty += N | unavailableQty >= N |
| 盘点调整 | ±N 到指定类型 | 调整后 >= 0 |

### 每次操作必须
1. **校验约束**（库存量够不够）
2. **更新库存**（Inventory 记录）
3. **记录流水**（InventoryTransaction，不可变，含变动后余额）

### 创建入库单
1. inboundOrderCode 全局唯一
2. warehouseCode 必须存在
3. skuCode 通过调用 goods 服务校验存在性
4. 状态初始化为 PROCESSING

### 确认入库单
1. 遍历 items：
   - availableQty += N（所有类型入库单统一增加可用库存）
2. 每个 item 记录 1 条流水

### 创建出库单
1. outboundOrderCode 全局唯一
2. warehouseCode 必须存在
3. 如果 sourceType = SALES_ORDER：
   - 预检 availableQty >= quantity
   - 执行锁定：availableQty -= N, lockedQty += N
   - 每个 item 记录 1 条锁定流水（ORDER_LOCK）
4. 如果 sourceType = PURCHASE_RETURN / MANUAL / TRANSFER：预检 availableQty >= quantity（确认时才扣减）
5. 状态初始化为 PROCESSING

### 确认出库单
1. 仅 PROCESSING 可确认
2. 遍历 items：
   - 如果 sourceType = SALES_ORDER：lockedQty -= N，记录 1 条出库流水（ORDER_OUTBOUND）
   - 如果 sourceType = PURCHASE_RETURN / MANUAL / TRANSFER：availableQty -= N，记录 1 条出库流水
3. 状态变更为 CONFIRMED

### 取消出库单
1. 仅 PENDING 可取消
2. 如果 sourceType = SALES_ORDER：
   - 遍历 items：lockedQty -= N, availableQty += N
   - 每个 item 记录 1 条解锁流水（ORDER_UNLOCK）
3. 状态变更为 CANCELLED

---

## 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 5001 | WAREHOUSE_NOT_FOUND | 仓库不存在 |
| 5002 | WAREHOUSE_CODE_DUPLICATE | 仓库code已存在 |
| 5003 | INVENTORY_NOT_FOUND | 库存记录不存在 |
| 5004 | INSUFFICIENT_AVAILABLE | 可用库存不足 |
| 5005 | INSUFFICIENT_LOCKED | 待发库存不足 |
| 5006 | INSUFFICIENT_UNAVAILABLE | 不可用库存不足 |
| 5007 | IB_NOT_FOUND | 入库单不存在 |
| 5008 | IB_CODE_DUPLICATE | 入库单code已存在 |
| 5009 | OB_NOT_FOUND | 出库单不存在 |
| 5010 | OB_CODE_DUPLICATE | 出库单code已存在 |

---

## 文件结构

```
waves-inventory/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/inventory/
    │   ├── WavesInventoryApplication.kt
    │   ├── entity/
    │   │   ├── Warehouse.kt
    │   │   ├── Inventory.kt
    │   │   ├── InventoryTransaction.kt
    │   │   ├── InboundOrder.kt               # + InboundOrderItem
    │   │   └── OutboundOrder.kt              # + OutboundOrderItem
    │   ├── dto/
    │   │   ├── WarehouseDto.kt
    │   │   ├── InventoryDto.kt
    │   │   ├── InventoryTransactionDto.kt
    │   │   ├── InboundOrderDto.kt
    │   │   └── OutboundOrderDto.kt
    │   ├── service/
    │   │   ├── WarehouseService.kt
    │   │   ├── InventoryService.kt           # 库存操作核心（锁定/解锁/在途/调整）
    │   │   ├── InboundOrderService.kt
    │   │   ├── OutboundOrderService.kt
    │   │   └── GoodsClient.kt               # RestTemplate 调用 goods 服务
    │   ├── controller/
    │   │   ├── WarehouseController.kt
    │   │   ├── InventoryController.kt        # 库存查询 + 操作 + 流水
    │   │   ├── InboundOrderController.kt
    │   │   └── OutboundOrderController.kt
    │   └── exception/
    │       └── GlobalExceptionHandler.kt
    └── resources/
        └── application.properties
```

---

## 配置

### application.properties
```properties
server.port=8086
spring.application.name=waves-inventory
goods.service.url=http://localhost:8081
```

### pom.xml 依赖
- waves-common
- spring-boot-starter-web
- spring-boot-starter-validation
- kotlin + jackson-module-kotlin

### BOM 新增
waves-inventory 模块声明

### Gateway 新增路由
```
/api/warehouse/**           → 8086
/api/inventory/**           → 8086
/api/inbound-order/**       → 8086
/api/outbound-order/**      → 8086
```

---

## 与其他模块联动

```
采购模块                              订单模块
  │                                    │
  │ 采购发运（仅变更PO状态）            │ 创建订单
  │                                    │ POST /inventory/lock
  │                                    ├──────►┌──────────┐
  │ 采购收货确认                        │       │  库存中心  │
  │ 自动创建入库单+确认                 │       │          │
  ├───────────────────────────────────►│       │          │
  │                                    │       │          │     │ 订单发货
  │                                    │       │          │◄────┤ 创建出库单
  │                                    │       │          │     │ 订单取消
  │                                    │       │          │◄────┤ POST /inventory/unlock
  │                                    │       └──────────┘
  │                                    │
  │                                    │ 退货入库 │ 调拨
  │                                    │ 创建入库单│ 创建入库单 + 出库单
```

---

## 示例流程

```bash
# 1. 创建仓库
curl -X POST http://localhost:8086/api/warehouse \
  -H "Content-Type: application/json" \
  -d '{"code":"WH-SZ-01","name":"深圳一号仓","address":"深圳市xx区","type":"SELF_OWNED"}'

# 2. 采购收货 → 创建入库单（由采购模块确认收货时自动调用）
curl -X POST http://localhost:8086/api/inbound-order \
  -H "Content-Type: application/json" \
  -d '{
    "inboundOrderCode":"IB-20260609-001",
    "warehouseCode":"WH-SZ-01",
    "sourceType":"PURCHASE_RECEIVE",
    "sourceCode":"RO-001",
    "items":[{"skuCode":"IP15-BLK-128","quantity":100}]
  }'

# 3. 确认入库（可用+100）
curl -X PUT http://localhost:8086/api/inbound-order/1/confirm

# 4. 查看库存（可用=100）
curl http://localhost:8086/api/inventory/WH-SZ-01/IP15-BLK-128

# 5. 销售订单 → 锁定库存
curl -X POST http://localhost:8086/api/inventory/lock \
  -H "Content-Type: application/json" \
  -d '{"warehouseCode":"WH-SZ-01","skuCode":"IP15-BLK-128","quantity":10,"referenceCode":"SO-001","referenceType":"SALES_ORDER"}'

# 6. 查看库存（可用=90, 待发=10）
curl http://localhost:8086/api/inventory/WH-SZ-01/IP15-BLK-128

# 7. 订单发货 → 创建出库单
curl -X POST http://localhost:8086/api/outbound-order \
  -H "Content-Type: application/json" \
  -d '{
    "outboundOrderCode":"OB-20260609-001",
    "warehouseCode":"WH-SZ-01",
    "sourceType":"SALES_ORDER",
    "sourceCode":"SO-001",
    "items":[{"skuCode":"IP15-BLK-128","quantity":10}]
  }'

# 8. 确认出库（扣减待发）
curl -X PUT http://localhost:8086/api/outbound-order/1/confirm

# 9. 查看库存（可用=90, 待发=0）
curl http://localhost:8086/api/inventory/WH-SZ-01/IP15-BLK-128

# 10. 查看库存流水
curl "http://localhost:8086/api/inventory/transaction?warehouseCode=WH-SZ-01&skuCode=IP15-BLK-128"

# 11. 质检冻结
curl -X POST http://localhost:8086/api/inventory/quality-hold \
  -H "Content-Type: application/json" \
  -d '{"warehouseCode":"WH-SZ-01","skuCode":"IP15-BLK-128","quantity":5,"referenceCode":"QC-001","referenceType":"QUALITY_CHECK"}'

# 12. 盘点调整
curl -X POST http://localhost:8086/api/inventory/adjustment \
  -H "Content-Type: application/json" \
  -d '{"warehouseCode":"WH-SZ-01","skuCode":"IP15-BLK-128","qtyType":"AVAILABLE","quantity":-3,"referenceCode":"ADJ-001","referenceType":"STOCKTAKE"}'
```

---

## 实施步骤

1. waves-common 新增枚举（WarehouseType, InventoryTxType, InventoryQtyType, InboundSourceType, InboundOrderStatus, OutboundSourceType, OutboundOrderStatus）+ 错误码 5001-5010
2. waves-bom 新增 waves-inventory 模块声明
3. 创建 waves-inventory 模块骨架
4. 创建实体：Warehouse, Inventory, InventoryTransaction, InboundOrder+Item, OutboundOrder+Item
5. 创建 GoodsClient（RestTemplate 调用 goods 服务校验 SKU）
6. 创建所有 DTO
7. 创建 InventoryService（库存操作核心，所有数量变化+流水记录）
8. 创建 InboundOrderService、OutboundOrderService、WarehouseService
9. 创建所有 Controller + GlobalExceptionHandler
10. 更新 Gateway 路由
11. 编写测试脚本验证
