# 采购模块（waves-purchase）设计文档

## Context

新建独立微服务 waves-purchase（port 8085），支持供应商管理、采购单、多采购单收货、采购退货、成本分析。通过 RestTemplate 调用 waves-goods 校验 SKU 存在性。

---

## 实体设计

### Supplier（供应商）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 供应商编码，全局唯一 |
| name | String | 供应商名称 |
| contactName | String | 联系人 |
| contactPhone | String | 联系电话 |
| address | String | 地址 |
| status | Int | 1=启用, 0=停用 |

### PurchaseOrder（采购单）

| 字段 | 类型 | 说明 |
|------|------|------|
| purchaseOrderCode | String | 采购单编码，全局唯一 |
| supplierCode | String | 供应商编码 |
| status | PurchaseOrderStatus | 采购单状态 |
| totalAmount | BigDecimal | 总金额（从 items 计算） |
| items | MutableList\<PurchaseOrderItem\> | 采购单项列表 |

### PurchaseOrderItem（采购单项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | 产品SKU编码 |
| quantity | Int | 采购数量 |
| unitPrice | BigDecimal | 单价 |
| receivedQuantity | Int | 已收货数量（运行时从收货单计算） |

### PurchaseOrderStatus 枚举

```
DRAFT → SUBMITTED → CONFIRMED → SHIPPED → PARTIAL_RECEIVED → FULLY_RECEIVED → CLOSED
                                    ↓
                               CANCELLED
```

> SHIPPED：供应商已发货，货物在途。在途状态由采购单追踪，不涉及库存模块。

### ReceiveOrder（收货单，支持多采购单）

| 字段 | 类型 | 说明 |
|------|------|------|
| receiveOrderCode | String | 收货单编码，全局唯一 |
| supplierCode | String | 供应商编码 |
| warehouseCode | String | 目标仓库编码 |
| status | ReceiveOrderStatus | 收货单状态 |
| items | MutableList\<ReceiveOrderItem\> | 收货项列表 |

### ReceiveOrderItem（收货项，关联采购单项）

| 字段 | 类型 | 说明 |
|------|------|------|
| purchaseOrderCode | String | 关联的采购单编码 |
| skuCode | String | SKU编码 |
| quantity | Int | 本次收货数量 |

### ReceiveOrderStatus 枚举

```
DRAFT → CONFIRMED
```

### PurchaseReturn（采购退货）

| 字段 | 类型 | 说明 |
|------|------|------|
| returnCode | String | 退货单编码，全局唯一 |
| supplierCode | String | 供应商编码 |
| purchaseOrderCode | String? | 关联采购单（可选） |
| status | ReturnStatus | 退货状态 |
| items | MutableList\<ReturnItem\> | 退货项列表 |

### ReturnItem（退货项）

| 字段 | 类型 | 说明 |
|------|------|------|
| skuCode | String | SKU编码 |
| quantity | Int | 退货数量 |
| unitPrice | BigDecimal | 退货单价 |

### ReturnStatus 枚举

```
DRAFT → SUBMITTED → RETURNED
```

---

## API 设计

### 供应商 `/api/supplier`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/supplier` | 创建供应商 |
| PUT | `/api/supplier/code/{supplierCode}` | 更新供应商 |
| GET | `/api/supplier/code/{supplierCode}` | 查询供应商 |
| GET | `/api/supplier` | 列出所有供应商 |
| GET | `/api/supplier/code/{code}` | 按code查询 |

### 采购单 `/api/purchase-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/purchase-order` | 创建采购单（校验supplierCode、skuCode） |
| PUT | `/api/purchase-order/code/{purchaseOrderCode}` | 更新采购单（仅DRAFT可编辑） |
| GET | `/api/purchase-order/code/{purchaseOrderCode}` | 查询采购单详情（含items、已收货量） |
| GET | `/api/purchase-order` | 列出所有采购单 |
| GET | `/api/purchase-order/code/{purchaseOrderCode}` | 按编码查询 |
| PUT | `/api/purchase-order/code/{purchaseOrderCode}/submit` | 提交（DRAFT→SUBMITTED） |
| PUT | `/api/purchase-order/code/{purchaseOrderCode}/confirm` | 确认（SUBMITTED→CONFIRMED） |
| PUT | `/api/purchase-order/code/{purchaseOrderCode}/ship` | 发运（CONFIRMED→SHIPPED） |
| PUT | `/api/purchase-order/code/{purchaseOrderCode}/cancel` | 取消（DRAFT/SUBMITTED→CANCELLED） |

### 收货单 `/api/receive-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/receive-order` | 创建收货单（可关联多个采购单，校验收货量≤待收量） |
| GET | `/api/receive-order/code/{receiveOrderCode}` | 查询收货单详情 |
| GET | `/api/receive-order` | 列出所有收货单 |
| PUT | `/api/receive-order/code/{receiveOrderCode}/confirm` | 确认收货（更新采购单已收量、触发状态变更） |

### 采购退货 `/api/purchase-return`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/purchase-return` | 创建退货单 |
| GET | `/api/purchase-return/code/{returnCode}` | 查询退货单详情 |
| GET | `/api/purchase-return` | 列出所有退货单 |
| PUT | `/api/purchase-return/code/{returnCode}/submit` | 提交退货 |
| PUT | `/api/purchase-return/code/{returnCode}/confirm` | 确认退货完成 |

### 成本分析 `/api/purchase-analysis`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/purchase-analysis/by-supplier` | 按供应商统计采购金额 |
| GET | `/api/purchase-analysis/by-sku` | 按SKU统计采购量/均价 |
| GET | `/api/purchase-analysis/summary` | 采购总览（总金额、总单数、供应商数） |

---

## 核心业务逻辑

### 创建采购单
1. purchaseOrderCode 全局唯一
2. supplierCode 必须存在
3. 每个 skuCode 通过 GoodsClient 调用 goods 服务校验存在性
4. 计算 totalAmount = Σ(item.quantity × item.unitPrice)
5. 状态初始化为 DRAFT

### 采购发运
1. 仅 CONFIRMED 状态可发运
2. 状态变更为 SHIPPED
3. 不涉及库存操作（在途状态由采购单追踪）

### 创建收货单（支持多采购单）
1. receiveOrderCode 全局唯一
2. warehouseCode 必须存在（调用库存模块校验）
3. 每个 ReceiveOrderItem 的 purchaseOrderCode 必须是 SHIPPED 状态的采购单
4. 每个 skuCode 的累计收货量不能超过对应采购单的 quantity
5. 一个收货单的 items 可以来自不同采购单

### 确认收货
1. 遍历收货单项，更新对应采购单 item 的已收货量
2. 检查采购单是否全部收货 → 更新采购单状态为 FULLY_RECEIVED
3. 部分收货 → PARTIAL_RECEIVED
4. 调用库存模块：自动创建并确认入库单（sourceType=PURCHASE_RECEIVE，sourceCode=receiveOrderCode），增加可用库存

### 创建退货单
1. 可选关联采购单（purchaseOrderCode），如果关联则校验退货量≤已收量
2. 校验 skuCode 存在

### 成本分析
- by-supplier：按 supplierCode 聚合 CONFIRMED+ 状态的采购单金额
- by-sku：按 skuCode 聚合采购数量和金额，计算均价
- summary：总采购金额、采购单数、活跃供应商数

---

## 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 4001 | SUPPLIER_NOT_FOUND | 供应商不存在 |
| 4002 | SUPPLIER_CODE_DUPLICATE | 供应商code已存在 |
| 4003 | PO_NOT_FOUND | 采购单不存在 |
| 4004 | PO_CODE_DUPLICATE | 采购单code已存在 |
| 4005 | PO_STATUS_INVALID | 采购单状态不允许此操作 |
| 4006 | RO_NOT_FOUND | 收货单不存在 |
| 4007 | RO_CODE_DUPLICATE | 收货单code已存在 |
| 4008 | RECEIVE_QTY_EXCEED | 收货数量超过采购数量 |
| 4009 | RETURN_NOT_FOUND | 退货单不存在 |
| 4010 | RETURN_CODE_DUPLICATE | 退货单code已存在 |

---

## 文件结构

```
waves-purchase/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/purchase/
    │   ├── WavesPurchaseApplication.kt
    │   ├── entity/
    │   │   ├── Supplier.kt
    │   │   ├── PurchaseOrder.kt              # + PurchaseOrderItem
    │   │   ├── ReceiveOrder.kt               # + ReceiveOrderItem
    │   │   └── PurchaseReturn.kt             # + ReturnItem
    │   ├── dto/
    │   │   ├── SupplierDto.kt
    │   │   ├── PurchaseOrderDto.kt
    │   │   ├── ReceiveOrderDto.kt
    │   │   ├── PurchaseReturnDto.kt
    │   │   └── PurchaseAnalysisDto.kt
    │   ├── service/
    │   │   ├── SupplierService.kt
    │   │   ├── PurchaseOrderService.kt
    │   │   ├── ReceiveOrderService.kt
    │   │   ├── PurchaseReturnService.kt
    │   │   ├── PurchaseAnalysisService.kt
    │   │   ├── GoodsClient.kt               # RestTemplate 调用 goods 服务
    │   │   └── InventoryClient.kt           # RestTemplate 调用库存服务
    │   ├── controller/
    │   │   ├── SupplierController.kt
    │   │   ├── PurchaseOrderController.kt
    │   │   ├── ReceiveOrderController.kt
    │   │   ├── PurchaseReturnController.kt
    │   │   └── PurchaseAnalysisController.kt
    │   └── exception/
    │       └── GlobalExceptionHandler.kt
    └── resources/
        └── application.properties
```

---

## 配置

### application.properties
```properties
server.port=8085
spring.application.name=waves-purchase
goods.service.url=http://localhost:8081
inventory.service.url=http://localhost:8086
```

### pom.xml 依赖
- waves-common
- spring-boot-starter-web
- spring-boot-starter-validation
- kotlin + jackson-module-kotlin
- 不依赖 waves-goods（通过 REST 调用）

### BOM 新增
waves-purchase 模块声明

### Gateway 新增路由
```
/api/supplier/**          → 8085
/api/purchase-order/**    → 8085
/api/receive-order/**     → 8085
/api/purchase-return/**   → 8085
/api/purchase-analysis/** → 8085
```

---

## 示例流程

```bash
# 1. 创建供应商
curl -X POST http://localhost:8085/api/supplier \
  -H "Content-Type: application/json" \
  -d '{"code":"SUP-01","name":"深圳电子供应商","contactName":"张三","contactPhone":"13800138000"}'

# 2. 创建采购单
curl -X POST http://localhost:8085/api/purchase-order \
  -H "Content-Type: application/json" \
  -d '{
    "purchaseOrderCode":"PO-20260609-001",
    "supplierCode":"SUP-01",
    "items":[
      {"skuCode":"IP15-BLK-128","quantity":100,"unitPrice":4500},
      {"skuCode":"AIRPODS-PRO-WHT","quantity":200,"unitPrice":1200}
    ]
  }'

# 3. 提交采购单
curl -X PUT http://localhost:8085/api/purchase-order/1/submit

# 4. 确认采购单
curl -X PUT http://localhost:8085/api/purchase-order/1/confirm

# 5. 采购发运
curl -X PUT http://localhost:8085/api/purchase-order/1/ship

# 6. 创建第二个采购单（同一供应商）
curl -X POST http://localhost:8085/api/purchase-order \
  -H "Content-Type: application/json" \
  -d '{
    "purchaseOrderCode":"PO-20260609-002",
    "supplierCode":"SUP-01",
    "items":[
      {"skuCode":"IP15-BLK-128","quantity":50,"unitPrice":4600}
    ]
  }'

# 7. 创建收货单（关联两个采购单的 IP15-BLK-128）
curl -X POST http://localhost:8085/api/receive-order \
  -H "Content-Type: application/json" \
  -d '{
    "receiveOrderCode":"RO-20260609-001",
    "supplierCode":"SUP-01",
    "warehouseCode":"WH-SZ-01",
    "items":[
      {"purchaseOrderCode":"PO-20260609-001","skuCode":"IP15-BLK-128","quantity":80},
      {"purchaseOrderCode":"PO-20260609-002","skuCode":"IP15-BLK-128","quantity":30}
    ]
  }'

# 8. 确认收货（更新PO已收量 + 调库存创建入库单并确认）
curl -X PUT http://localhost:8085/api/receive-order/1/confirm

# 9. 查看采购单状态（应为 PARTIAL_RECEIVED / FULLY_RECEIVED）
curl http://localhost:8085/api/purchase-order/1
curl http://localhost:8085/api/purchase-order/2

# 10. 创建退货单
curl -X POST http://localhost:8085/api/purchase-return \
  -H "Content-Type: application/json" \
  -d '{
    "returnCode":"RT-20260609-001",
    "supplierCode":"SUP-01",
    "purchaseOrderCode":"PO-20260609-001",
    "items":[
      {"skuCode":"IP15-BLK-128","quantity":5,"unitPrice":4500}
    ]
  }'

# 11. 成本分析
curl http://localhost:8085/api/purchase-analysis/by-supplier
curl http://localhost:8085/api/purchase-analysis/by-sku
curl http://localhost:8085/api/purchase-analysis/summary
```

---

## 实施步骤

1. waves-common 新增枚举（PurchaseOrderStatus、ReceiveOrderStatus、ReturnStatus）+ 错误码 4001-4010
2. waves-bom 新增 waves-purchase 模块声明
3. 创建 waves-purchase 模块骨架（pom.xml、Application、application.properties）
4. 创建实体：Supplier、PurchaseOrder+Item、ReceiveOrder+Item、PurchaseReturn+Item
5. 创建 GoodsClient（RestTemplate 调用 goods 服务校验 SKU）
6. 创建 InventoryClient（RestTemplate 调用库存服务，用于校验仓库、创建入库单）
7. 创建所有 DTO
8. 创建所有 Service（含发运逻辑、收货联动采购单状态+库存入库、成本分析）
9. 创建所有 Controller + GlobalExceptionHandler
10. 更新 Gateway 路由
11. 编写测试脚本验证
