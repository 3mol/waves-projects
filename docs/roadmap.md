# Waves 产品路线图

## 已完成

### 产品中心（waves-goods）
- SPU / 单品SKU / 组合品SKU
- 分类、属性定义、属性组（required 在属性组中定义）
- 平台上架商品（Goods）：关联产品SKU、商品属性 + 平台属性
- 双属性体系：商品属性（三元组，来自属性组）、平台属性（ASIN/FNSKU等）
- API Gateway 路由

---

## 后续模块规划

### 阶段一：库存与采购

#### 1. 采购模块（waves-purchase）
供应商管理 + 采购单 + 入库

**核心实体**：

| 实体 | 说明 |
|------|------|
| Supplier | 供应商（code, name, contact, status） |
| PurchaseOrder | 采购单（code, supplierCode, status, totalAmount） |
| PurchaseOrderItem | 采购单项（purchaseOrderCode, skuCode, quantity, unitPrice） |

**采购单状态流**：
```
DRAFT → SUBMITTED → CONFIRMED → PARTIAL_RECEIVED → RECEIVED → CLOSED
                                    ↓
                               CANCELLED
```

**核心 API**：
- `POST /api/purchase-order` — 创建采购单
- `PUT /api/purchase-order/{code}/submit` — 提交审批
- `PUT /api/purchase-order/{code}/confirm` — 确认采购
- `POST /api/purchase-order/{code}/receive` — 收货入库（触发库存增加）
- `GET /api/purchase-order` — 查询采购单列表

**入库联动**：收货确认后调用库存模块，按 SKU 增加可用库存。

---

#### 2. 库存模块（waves-inventory）
仓库管理 + SKU 库存 + 库存流水

**核心实体**：

| 实体 | 说明 |
|------|------|
| Warehouse | 仓库（code, name, address, status） |
| Inventory | 库存记录（warehouseCode, skuCode, availableQty, lockedQty） |
| InventoryTransaction | 库存流水（warehouseCode, skuCode, txType, quantity, refCode, refType） |

**库存事务类型（txType）**：

| 类型 | 说明 | 可用库存变化 |
|------|------|-------------|
| PURCHASE_IN | 采购入库 | +N |
| ORDER_LOCK | 订单锁定 | -N(available), +N(locked) |
| ORDER_UNLOCK | 订单释放锁定 | +N(available), -N(locked) |
| ORDER_OUT | 订单出库 | -N(locked) |
| RETURN_IN | 退货入库 | +N |
| ADJUSTMENT | 盘点调整 | ±N |

**核心 API**：
- `GET /api/inventory/{warehouseCode}/{skuCode}` — 查询SKU库存
- `GET /api/inventory` — 查询所有库存
- `POST /api/inventory/lock` — 锁定库存（订单创建时调用）
- `POST /api/inventory/unlock` — 解锁库存（订单取消时调用）
- `POST /api/inventory/out` — 出库（发货时调用）
- `POST /api/inventory/in` — 入库（采购收货 / 退货时调用）
- `GET /api/inventory/transactions` — 查询库存流水
- `GET /api/warehouse` — 仓库 CRUD

**库存操作约束**：
- 锁定：availableQty >= lockQuantity
- 出库：lockedQty >= outQuantity
- 所有操作记录流水（不可变，审计用）

---

### 阶段二：销售订单与履约

#### 3. 销售订单模块（waves-order）
改造现有订单模块，对接平台商品

**核心实体**：

| 实体 | 说明 |
|------|------|
| SalesOrder | 销售订单（code, platformOrderNo, salesPlatform, goodsId, status, totalAmount） |
| SalesOrderItem | 订单项（salesOrderCode, goodsId, platformSku, skuCode, quantity, unitPrice） |

**订单状态流**：
```
PENDING_PAYMENT → PAID → LOCKED（库存已锁）→ PICKING（拣货中）
    → PACKED（已打包）→ SHIPPED（已发货）→ DELIVERED（已签收）→ COMPLETED
                                                              ↓
                                                         CANCELLED（各阶段可取消，触发库存释放）
```

**核心 API**：
- `POST /api/sales-order` — 创建销售订单（调用库存锁定）
- `PUT /api/sales-order/{code}/pay` — 确认支付
- `PUT /api/sales-order/{code}/cancel` — 取消订单（调用库存解锁）
- `GET /api/sales-order` — 查询订单列表
- `GET /api/sales-order/{code}` — 查询订单详情

**与现有模块联动**：
- 创建订单 → 调用库存模块锁定库存
- 取消订单 → 调用库存模块解锁库存
- 订单发货 → 调用库存模块出库 + 调用包裹模块创建包裹

---

#### 4. 包裹模块（waves-package）
打包管理 + 包裹追踪

**核心实体**：

| 实体 | 说明 |
|------|------|
| Package | 包裹（code, salesOrderCode, warehouseCode, status, weight） |
| PackageItem | 包裹项（packageCode, skuCode, quantity） |
| PackageTracking | 包裹轨迹（packageCode, location, status, timestamp） |

**包裹状态流**：
```
CREATED → PICKED（已拣货）→ PACKED（已打包）→ HANDED_OVER（已交物流）
    → IN_TRANSIT → DELIVERED → COMPLETED
```

**核心 API**：
- `POST /api/package` — 创建包裹（关联订单项）
- `PUT /api/package/{code}/pack` — 确认打包（称重、贴标）
- `PUT /api/package/{code}/handover` — 交接物流
- `GET /api/package/by-order/{salesOrderCode}` — 按订单查包裹
- `GET /api/package/{code}/tracking` — 查询包裹轨迹

---

#### 5. 物流模块（waves-logistics）
物流渠道 + 物流单 + 运费计算

**核心实体**：

| 实体 | 说明 |
|------|------|
| LogisticsChannel | 物流渠道（code, name, carrier, enabled） |
| Shipment | 物流单（code, packageCode, channelCode, trackingNo, status） |
| ShipmentEvent | 物流事件（shipmentCode, eventTime, location, description） |
| FreightTemplate | 运费模板（channelCode, destinationZone, firstWeight, additionalWeight） |

**物流单状态流**：
```
CREATED → LABEL_PRINTED → PICKED_UP → IN_TRANSIT → CUSTOMS → OUT_FOR_DELIVERY
    → DELIVERED → COMPLETED
    ↓
EXCEPTION（异常件：清关失败、丢件、退回等）
```

**核心 API**：
- `GET /api/logistics/channel` — 物流渠道 CRUD
- `POST /api/shipment` — 创建物流单（选择渠道、生成追踪号）
- `PUT /api/shipment/{code}/tracking` — 更新物流轨迹（Webhook 接收）
- `GET /api/shipment/{code}/events` — 查询物流事件
- `POST /api/shipment/{code}/freight` — 计算运费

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
      │  采购    │  │  库存    │  │ (改造)   │
      └─────┬────┘  └────┬─────┘  └─────┬────┘
            │            │              │
            │ 采购入库    │ 锁定/解锁    │ 创建/取消
            └───────────►│◄─────────────┘
                         │
                    出库  │  发货
                         ▼
                  ┌──────────┐
                  │ package  │ 包裹
                  └─────┬────┘
                        │ 交接
                        ▼
                  ┌──────────┐
                  │logistics │ 物流
                  └──────────┘
```

## 新增服务与端口

| 模块 | 端口 | 说明 |
|------|------|------|
| waves-purchase | 8085 | 采购服务 |
| waves-inventory | 8086 | 库存服务 |
| waves-order | 8082 | 改造现有订单为销售订单 |
| waves-package | 8087 | 包裹服务 |
| waves-logistics | 8088 | 物流服务 |

## 实施优先级

| 优先级 | 模块 | 前置依赖 | 预估工作量 |
|--------|------|----------|-----------|
| P0 | waves-inventory | waves-goods | 基础模块，后续所有模块依赖 |
| P0 | waves-purchase | waves-goods, waves-inventory | 采购入库联动库存 |
| P1 | waves-order 改造 | waves-goods, waves-inventory | 订单对接商品 + 库存锁定 |
| P1 | waves-package | waves-order, waves-inventory | 打包出库联动 |
| P2 | waves-logistics | waves-package | 物流追踪 + 运费 |
