# 结算模块（waves-settlement）设计文档

## Context

现有 `waves-settlement` 是绑定旧 Order 模型的简单"订单→结算→完成"实现，与当前的 SPU/SKU/采购/库存/订单/物流多模块架构完全脱节，且没有任何其它模块依赖它。本次整体重写为面向真实电商业务的结算中心：跟踪**谁欠谁多少钱**、**这笔钱对应哪笔业务单据**、**钱实际付了没**。

**模块边界**：

```
waves-settlement（结算服务）
  ├── 结算明细 SettlementItem   —— 每笔业务单据产生一条（不可变，由源模块触发）
  ├── 结算单   SettlementOrder  —— 按对象+周期归集明细，跟踪对账与支付状态
  └── 收付款   Payment          —— 实际资金流水（多次付款/部分付款/冲抵）
```

**与其它模块的联动方向**：

```
waves-purchase  ──┐  入库 CONFIRMED / 退货 RETURNED
                 │
waves-logistics ──┼─► waves-settlement  （源模块主动触发明细生成）
                 │     POST /api/settlement-item
waves-order     ──┘   销售订单 SHIPPED
```

源模块在业务状态到达"不可撤销"的瞬间调用结算模块创建明细，所有金额数据由源模块打包传入，结算模块不需要反向查询源单据（避免循环依赖）。

---

## 实体设计

### SettlementItem（结算明细，不可变）

每笔业务单据对应一条明细。一经创建不可修改，只能通过反向冲抵（如采购退货）或作废处理。

| 字段 | 类型 | 说明 |
|------|------|------|
| itemCode | String | 明细编码，全局唯一 |
| direction | SettlementDirection | `PAYABLE`（应付）/ `RECEIVABLE`（应收），由源单据类型决定 |
| counterpartyType | CounterpartyType | 结算对象类型 |
| counterpartyCode | String | 供应商编码 / 物流商 / 客户编码 / 平台编码 |
| sourceType | SettlementSourceType | 源单据类型 |
| sourceCode | String | 源单据编码（如 `IB-xxx` / `SHP-xxx` / `SO-xxx` / `PR-xxx`） |
| amount | BigDecimal | 带符号金额：应付/应收为正，冲抵为负 |
| quantity | BigDecimal? | 业务数量（如采购数量、包裹重量），仅用于审计 |
| unitPrice | BigDecimal? | 单价 / 单位运费，仅用于审计 |
| remark | String? | 备注 |
| settlementOrderCode | String? | 已归集到的结算单编码（null 表示待归集） |
| billedAt | LocalDateTime | 生成时间 |

**约束**：
- `(sourceType, sourceCode)` 全局唯一 —— 同一张源单据只能生成一条明细（幂等）
- 一旦 `settlementOrderCode` 被绑定，不可解绑（结算单作废时整体释放）

### SettlementOrder（结算单）

一个结算对象在一个周期内的明细汇总。

| 字段 | 类型 | 说明 |
|------|------|------|
| settlementOrderCode | String | 结算单编码，全局唯一 |
| direction | SettlementDirection | `PAYABLE` / `RECEIVABLE`，与明细方向一致 |
| counterpartyType | CounterpartyType | 结算对象类型 |
| counterpartyCode | String | 结算对象编码 |
| counterpartyName | String | 结算对象名称（冗余，便于审计） |
| periodStart | LocalDate | 周期开始（含） |
| periodEnd | LocalDate | 周期结束（含） |
| totalAmount | BigDecimal | 汇总金额 = 所有明细 amount 之和（正数） |
| paidAmount | BigDecimal | 已收/已付款累计 |
| status | SettlementOrderStatus | 状态机见下文 |
| items | MutableList\<SettlementItem\> | 关联明细 |
| payments | MutableList\<Payment\> | 关联收付款 |
| remark | String? | 备注 |
| createdAt / confirmedAt / reconciledAt / closedAt | LocalDateTime? | 各状态时间戳 |

**约束**：
- 联合唯一键：`(counterpartyType, counterpartyCode, periodStart, periodEnd, direction)` —— 同对象同周期同方向只能有一张结算单
- 周期归集时只吸收 `settlementOrderCode == null` 且 `direction` 匹配的明细

### Payment（收付款记录，不可变）

实际资金流水。一笔结算单可对应多笔 Payment（支持部分付款、分次收款、冲抵）。

| 字段 | 类型 | 说明 |
|------|------|------|
| paymentCode | String | 收付款编码，全局唯一 |
| settlementOrderCode | String | 关联结算单 |
| direction | PaymentDirection | `PAYMENT`（付款，应付结算单）/ `RECEIPT`（收款，应收结算单） |
| amount | BigDecimal | 金额（正数） |
| paidAt | LocalDateTime | 实际收付时间 |
| channel | PaymentChannel | 收付渠道 |
| voucherNo | String? | 银行流水号 / 第三方支付单号 |
| remark | String? | 备注 |

### 枚举

#### SettlementDirection

| 值 | 说明 | 金额方向 |
|----|------|----------|
| PAYABLE | 应付（我们欠对方） | 付款 → 减少 |
| RECEIVABLE | 应收（对方欠我们） | 收款 → 减少 |

#### CounterpartyType

| 值 | 说明 |
|----|------|
| SUPPLIER | 供应商（应付 / 应收冲抵） |
| LOGISTICS | 物流商（应付运费） |
| CUSTOMER | 客户（应收） |
| PLATFORM | 平台（预留，v1 不使用） |

#### SettlementSourceType

| 值 | 源模块 | 触发状态 | direction | amount 符号 |
|----|--------|----------|-----------|-------------|
| PURCHASE_INBOUND | waves-purchase | 入库单 `CONFIRMED` | PAYABLE | + |
| PURCHASE_RETURN | waves-purchase | 采购退货 `RETURNED` | PAYABLE | −（冲抵） |
| SHIPMENT_FREIGHT | waves-logistics | 运单 `COMPLETED` | PAYABLE | + |
| SALES_ORDER | waves-order | 销售订单 `SHIPPED` | RECEIVABLE | + |

#### SettlementOrderStatus

```
DRAFT → CONFIRMED → RECONCILED → PARTIALLY_PAID ⇄ PAID → CLOSED
                       ↓ (作废，仅 DRAFT/CONFIRMED)
                    CANCELLED
```

| 值 | 说明 | 允许的操作 |
|----|------|------------|
| DRAFT | 草稿（已归集明细，但未确认） | 增删明细、confirm、cancel |
| CONFIRMED | 业务已确认（明细冻结） | reconcile、cancel |
| RECONCILED | 对账完成 | 支付/收款、close |
| PARTIALLY_PAID | 已部分收付 | 继续支付/收款、close |
| PAID | 已全额收付 | close |
| CLOSED | 已关闭（不可再变动） | —— |
| CANCELLED | 已作废（释放明细回待归集池） | —— |

#### PaymentChannel

| 值 | 说明 |
|----|------|
| BANK_TRANSFER | 银行转账 |
| ALIPAY | 支付宝 |
| WECHAT | 微信支付 |
| OFFSET | 冲抵（应付与应收互相抵消） |
| OTHER | 其它 |

---

## API 设计

### 结算明细 `/api/settlement-item`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/settlement-item` | 由源模块调用，生成一条明细（幂等：同 sourceType+sourceCode 重复调用返回已存在的） |
| GET | `/api/settlement-item/code/{itemCode}` | 查询明细 |
| GET | `/api/settlement-item` | 列出所有明细，支持 `?unbilled=true` 只看待归集 |
| GET | `/api/settlement-item/by-source/{sourceType}/{sourceCode}` | 按源单据查询（幂等检查用） |

**生成请求体**（由源模块构造）：

```json
{
  "itemCode": "SI-IB-20260623-001",
  "direction": "PAYABLE",
  "counterpartyType": "SUPPLIER",
  "counterpartyCode": "SUP-001",
  "sourceType": "PURCHASE_INBOUND",
  "sourceCode": "IB-20260623-001",
  "amount": 1000.00,
  "quantity": 100,
  "unitPrice": 10.00,
  "remark": "采购入库自动生成"
}
```

### 结算单 `/api/settlement-order`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/settlement-order` | 创建结算单（按对象+周期），自动吸收范围内未归集的同向明细 |
| GET | `/api/settlement-order/code/{code}` | 查询结算单（含 items + payments） |
| GET | `/api/settlement-order` | 列表，支持 `?counterpartyCode=&status=&direction=` 过滤 |
| GET | `/api/settlement-order/by-counterparty/{type}/{code}` | 按对象查询所有结算单 |
| PUT | `/api/settlement-order/code/{code}/confirm` | DRAFT → CONFIRMED |
| PUT | `/api/settlement-order/code/{code}/reconcile` | CONFIRMED → RECONCILED |
| PUT | `/api/settlement-order/code/{code}/cancel` | DRAFT/CONFIRMED → CANCELLED（释放明细） |
| PUT | `/api/settlement-order/code/{code}/close` | PAID → CLOSED |

**创建请求体**：

```json
{
  "settlementOrderCode": "SO-STL-202606-001",
  "direction": "PAYABLE",
  "counterpartyType": "SUPPLIER",
  "counterpartyCode": "SUP-001",
  "periodStart": "2026-06-01",
  "periodEnd": "2026-06-30",
  "remark": "6月供应商结算"
}
```

归集规则：根据 `direction` + `counterpartyType` + `counterpartyCode` 吸收所有 `settlementOrderCode == null` 的明细。`periodStart/End` 仅作为结算单的业务标注，不参与明细过滤（明细归属由"先来后到"决定，本月生成的明细优先归入本月结算单）。

### 收付款 `/api/payment`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/payment` | 登记一笔收/付款，自动累加 `paidAmount`，齐了就置为 PAID |
| GET | `/api/payment/code/{paymentCode}` | 查询 |
| GET | `/api/payment/by-settlement/{settlementOrderCode}` | 按结算单查询所有收付款 |

**请求体**：

```json
{
  "paymentCode": "PAY-20260705-001",
  "settlementOrderCode": "SO-STL-202606-001",
  "direction": "PAYMENT",
  "amount": 500.00,
  "paidAt": "2026-07-05T10:30:00",
  "channel": "BANK_TRANSFER",
  "voucherNo": "BK-20260705-8899",
  "remark": "6月货款首付"
}
```

`direction` 必须与结算单匹配（应付结算单只能记 PAYMENT，应收结算单只能记 RECEIPT）。

---

## 核心业务逻辑

### 明细生成（由源模块触发）

源模块在业务状态到达触发点时，调用 `POST /api/settlement-item`：

| 源模块 | 触发点 | 调用时机 | amount 计算 |
|--------|--------|----------|-------------|
| waves-purchase | 入库单 CONFIRMED | `InboundOrderService.confirm` 成功后 | `Σ(quantity × unitPrice)`，取自关联的采购单 |
| waves-purchase | 采购退货 RETURNED | `PurchaseReturnService.markReturned` 成功后 | `−(quantity × unitPrice)`（负数冲抵） |
| waves-logistics | 运单 COMPLETED | `ShipmentService.complete` 成功后 | `shipment.freight`（若为 null 跳过） |
| waves-order | 销售订单 SHIPPED | 所有履约单进入 SHIPPED 时 | `salesOrder.totalAmount` |

**幂等性**：`(sourceType, sourceCode)` 唯一约束保证重复触发不会产生多条。源模块调用失败不影响自身主流程（容错降级：日志告警，待对账时补偿）。

### 结算单创建（周期归集）

```
1. 校验 direction + counterpartyType + counterpartyCode + periodStart + periodEnd 未存在
2. direction 必须与待归集明细一致
3. 查询所有 settlementOrderCode == null 且匹配 direction + counterparty 的明细
4. 没有明细也允许创建（生成空结算单，等待后续明细归属）
5. 批量更新明细的 settlementOrderCode = 新结算单 code
6. totalAmount = Σ items.amount
7. status = DRAFT
```

### 收付款与部分付款

```
当 payment.amount 入账：
  paidAmount += amount
  如果 paidAmount == totalAmount → status = PAID
  如果 0 < paidAmount < totalAmount 且原 status ∈ {RECONCILED, PARTIALLY_PAID} → status = PARTIALLY_PAID
  校验：paidAmount + amount ≤ totalAmount，超出报 3006
```

### 作废（CANCELLED）

只有 `DRAFT` 和 `CONFIRMED` 状态可作废。作废时：
1. 释放所有关联明细（`settlementOrderCode` 置空）
2. `status = CANCELLED`
3. 已经 RECONCILED 或有 Payment 的结算单不可作废

### 状态流转校验

| 当前状态 | 允许的转移 |
|----------|------------|
| DRAFT | → CONFIRMED / CANCELLED |
| CONFIRMED | → RECONCILED / CANCELLED |
| RECONCILED | → PARTIALLY_PAID / PAID |
| PARTIALLY_PAID | → PAID |
| PAID | → CLOSED |
| CLOSED / CANCELLED | （终态） |

非法转移报 `3003 SETTLEMENT_STATUS_INVALID`。

---

## 跨模块联动设计

### 新增 waves-settlement-client 模块

源模块通过 Feign 调用结算模块，遵循 xxx-client 模块模式：

```
clients/settlement-client/
├── pom.xml
└── src/main/kotlin/cc/miaooo/waves/settlement/client/
    ├── SettlementFeignClient.kt       # @FeignClient(name="waves-settlement")
    └── dto/SettlementClientDto.kt     # CreateSettlementItemRequest, SettlementItemClientResponse
```

### 源模块改动

| 模块 | 改动 |
|------|------|
| waves-purchase | `pom.xml` 添加 `waves-settlement-client`；`InboundOrderService.confirm` 和 `PurchaseReturnService.markReturned` 成功后调用 `settlementFeignClient.createItem(...)` |
| waves-logistics | `pom.xml` 添加 `waves-settlement-client`；`ShipmentService.complete` 成功后调用 |
| waves-order | `pom.xml` 添加 `waves-settlement-client`；`SalesOrderService.refreshStatus` 检测到 SHIPPED 时调用 |

### 容错策略

源模块对结算调用失败**不阻塞主流程**，使用 try/catch 吞掉并记日志（与现有 Feign 调用风格一致）。后续可通过定时扫描 + 人工补偿，或在结算单创建时反查源单据状态修复。

---

## 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 3001 | SETTLEMENT_NOT_FOUND | 结算单不存在 |
| 3002 | SETTLEMENT_CODE_DUPLICATE | 结算单 code 已存在 |
| 3003 | SETTLEMENT_STATUS_INVALID | 结算单状态不允许此操作 |
| 3004 | SETTLEMENT_ITEM_NOT_FOUND | 结算明细不存在 |
| 3005 | SETTLEMENT_ITEM_ALREADY_BILLED | 明细已归集到其它结算单 |
| 3006 | PAYMENT_EXCEEDS_TOTAL | 收付款累计超出结算单总额 |
| 3007 | SETTLEMENT_ITEM_SOURCE_DUPLICATE | 同一源单据已生成过明细（幂等返回，不算严格错误，但被动调用时可观察） |
| 3008 | SETTLEMENT_PERIOD_DUPLICATE | 同对象同周期同方向结算单已存在 |
| 3009 | PAYMENT_DIRECTION_MISMATCH | 收付款方向与结算单 direction 不匹配 |
| 3010 | SETTLEMENT_DIRECTION_MISMATCH | 归集明细方向与结算单方向不一致 |

---

## 文件结构

```
waves-settlement/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/settlement/
    │   ├── WavesSettlementApplication.kt
    │   ├── entity/
    │   │   ├── SettlementItem.kt
    │   │   ├── SettlementOrder.kt
    │   │   └── Payment.kt
    │   ├── dto/
    │   │   ├── SettlementItemDto.kt       # CreateSettlementItemRequest, SettlementItemResponse
    │   │   ├── SettlementOrderDto.kt      # CreateSettlementOrderRequest, SettlementOrderResponse
    │   │   └── PaymentDto.kt              # CreatePaymentRequest, PaymentResponse
    │   ├── service/
    │   │   ├── SettlementItemService.kt
    │   │   ├── SettlementOrderService.kt  # 状态机 + 归集逻辑
    │   │   └── PaymentService.kt
    │   ├── controller/
    │   │   ├── SettlementItemController.kt
    │   │   ├── SettlementOrderController.kt
    │   │   └── PaymentController.kt
    │   └── exception/
    │       └── GlobalExceptionHandler.kt
    └── resources/
        └── application.properties

clients/settlement-client/
├── pom.xml
└── src/main/kotlin/cc/miaooo/waves/settlement/client/
    ├── SettlementFeignClient.kt
    └── dto/SettlementClientDto.kt
```

---

## 配置

### application.properties

```properties
server.port=8083
spring.application.name=waves-settlement
```

> 结算模块不反向调用其它服务，无需 `*.service.url` 配置。

### pom.xml 依赖

**waves-settlement**：waves-common + spring-boot-starter-web + spring-boot-starter-validation + jackson-module-kotlin（无 openfeign，因为不发起对外调用）

**waves-settlement-client**：waves-common + spring-cloud-starter-openfeign（仅契约）

### waves-bom 新增

`waves-settlement` 和 `waves-settlement-client` 两个模块声明

### waves-gateway 路由

```
/api/settlement-item/**   → 8083
/api/settlement-order/**  → 8083
/api/payment/**           → 8083
```

> 旧的 `/api/settlements/**` 路由块删除。

---

## 示例流程

```bash
# 前提：采购模块、物流模块、订单模块已注入 waves-settlement-client
#       当源单据到达触发状态时，自动调用结算模块生成明细

# 1. 查看待归集的应付明细（供应商）
curl http://localhost:8083/api/settlement-item?unbilled=true&direction=PAYABLE

# 2. 创建 6 月份供应商 SUP-001 的应付结算单（自动吸收该供应商所有未归集的应付明细）
curl -X POST http://localhost:8083/api/settlement-order \
  -H "Content-Type: application/json" \
  -d '{
    "settlementOrderCode": "SO-STL-202606-001",
    "direction": "PAYABLE",
    "counterpartyType": "SUPPLIER",
    "counterpartyCode": "SUP-001",
    "periodStart": "2026-06-01",
    "periodEnd": "2026-06-30",
    "remark": "6月供应商结算"
  }'

# 3. 查询结算单详情（应包含 items + payments）
curl http://localhost:8083/api/settlement-order/code/SO-STL-202606-001

# 4. 业务确认
curl -X PUT http://localhost:8083/api/settlement-order/code/SO-STL-202606-001/confirm

# 5. 对账完成
curl -X PUT http://localhost:8083/api/settlement-order/code/SO-STL-202606-001/reconcile

# 6. 首付款（部分）
curl -X POST http://localhost:8083/api/payment \
  -H "Content-Type: application/json" \
  -d '{
    "paymentCode": "PAY-20260705-001",
    "settlementOrderCode": "SO-STL-202606-001",
    "direction": "PAYMENT",
    "amount": 500.00,
    "paidAt": "2026-07-05T10:30:00",
    "channel": "BANK_TRANSFER",
    "voucherNo": "BK-8899"
  }'

# 7. 尾款付清
curl -X POST http://localhost:8083/api/payment \
  -H "Content-Type: application/json" \
  -d '{
    "paymentCode": "PAY-20260715-002",
    "settlementOrderCode": "SO-STL-202606-001",
    "direction": "PAYMENT",
    "amount": 500.00,
    "paidAt": "2026-07-15T14:00:00",
    "channel": "BANK_TRANSFER",
    "voucherNo": "BK-9001"
  }'

# 8. 关闭
curl -X PUT http://localhost:8083/api/settlement-order/code/SO-STL-202606-001/close

# 9. 物流应付结算单（类似流程，counterpartyType=LOGISTICS）
# 10. 客户应收结算单（direction=RECEIVABLE，payment direction=RECEIPT）
```

---

## 集成测试范围（waves-test）

新增 `SettlementE2ETest`，覆盖：

1. **采购入库自动生成明细** —— 创建采购单 → 收货确认 → 查询明细存在，amount 为正
2. **采购退货冲抵** —— 在同一供应商上生成退货 → 明细 amount 为负
3. **运单完成生成运费明细** —— 创建运单 → complete → 物流应付明细
4. **销售订单 SHIPPED 生成应收明细** —— 完整订单流程走通后，应收明细存在
5. **周期归集** —— 创建结算单，自动吸收所有未归集明细
6. **同周期重复创建失败** —— 3008
7. **状态流转** —— DRAFT → CONFIRMED → RECONCILED → PAID → CLOSED
8. **部分付款** —— 第一笔 Payment 后 status = PARTIALLY_PAID
9. **付款超额** —— 累计超出 totalAmount → 3006
10. **作废释放明细** —— DRAFT 状态作废后，明细 settlementOrderCode 恢复为 null
11. **方向不匹配** —— 应付结算单记收款 → 3009

测试依赖：goods / inventory / purchase / order / logistics / settlement 六个服务全部启动。

---

## 实施步骤

1. **waves-common**：新增 5 个枚举（SettlementDirection、CounterpartyType、SettlementSourceType、SettlementOrderStatus、PaymentChannel）+ 错误码 3001-3010；删除旧的 `SettlementStatus`
2. **waves-bom**：新增 `waves-settlement-client` 和 `waves-settlement` 声明
3. **waves-settlement-client**：创建 Feign 接口 + DTO
4. **waves-settlement**：删除旧代码；新建 3 个实体、3 组 DTO、3 个 Service、3 个 Controller + GlobalExceptionHandler
5. **waves-gateway**：替换 `/api/settlements/**` 为三组新路由
6. **waves-purchase**：添加 client 依赖，在 confirm/markReturned 钩子中调用结算
7. **waves-logistics**：添加 client 依赖，在 complete 钩子中调用结算
8. **waves-order**：添加 client 依赖，在 SHIPPED 状态钩子中调用结算
9. **waves-test**：新增 `SettlementE2ETest`，扩展 `TestFixture` 添加 `createSettlementOrder`、`createPayment` 辅助方法
10. **验证**：启动全部 6 个业务服务，运行集成测试套件，预期通过原 35 + 新增 11 = 46 个测试
