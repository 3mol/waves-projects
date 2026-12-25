# 阶段 3 · 第 3 站：财务成本核算与结算增强技术方案

> 状态：规划中（2026-12-13）
>
> 基准：`main`（`f45ad6b`）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 3 第 1 站 PR #86–#89 与第 2 站 PR #98–#102 已完成；本站覆盖汇率底座、采购成本构成与分摊、基于 CQRS 的仓库存货移动加权平均核算、红冲蓝减对存货价格快照的修改与全链路不可篡改审计，以及结算多币种、账期账龄、对账单差异核销与报表导出闭环）

---

## 1. 背景、目标与核心架构决策

阶段 3 前两站已落地跨服务数据字典（含 `CURRENCY`、`COST_ITEM_TYPE`）、平台多店铺主数据（`waves-base :8084`）、仓库区域/国家属性、三层渠道库存与平台可售上报闭环，并保持了 `waves-purchase :8085`、`waves-inventory :8086`、`waves-transfer :8087`、`waves-logistics :8088` 与 `waves-settlement :8083` 之间的严格解耦。

然而，在当前已投产的业务链路上，财务与成本口径仍停留在「单据金额记录」阶段，存在四大核心缺口：
1. **采购侧缺乏完整到仓成本构成**：`PurchaseOrder` 仅有单币种单价（`unitPrice`）与货款总额（`totalAmount`），缺少原币/汇率/含税与未税拆分、头程或采购附加费用（运费、关税、保险、杂费）分摊，以及收货后发票价差或费用补录/红冲的调账闭环。
2. **库存侧仅有数量台账，尚无存货成本台账**：`Inventory` 仅维护 `availableQty` / `lockedQty` / `inTransitQty` / `unavailableQty` 四量，入库单/出库单未承载单位成本与总成本；跨仓调拨在途库存（`inTransitQty`）与多包裹头程运费尚未资本化进入目的仓存货成本；既有预留事件 `TransferCompleted` 亦未消费。
3. **红冲蓝减与存货价格快照调整缺少可审计机制**：当出现采购发票价差、供应商折让、错录单价红冲、补录附加费用等场景时，直接覆写当前均价会丢失历史快照且极易在部分已出库或低库存场景下算出负单价；修改存货价格快照必须具备可追溯版本与不可篡改审计证据链。
4. **结算侧缺少多币种、账期账龄、对账核销与报表导出**：`SettlementOrder` 尚未限制同单币种一致性，实收实付缺少汇兑损益沉淀；缺少往来方账期配置与 AR/AP 账龄分析、面向供应商/物流商的对账单与差异核销闭环，以及接入 `waves-task` 的异步报表导出。

### 1.1 业务目标（三大主线）

1. **多币种汇率底座与采购成本闭环（`waves-base` + `waves-purchase`）**：
   - 在 `waves-base` 建立汇率主数据（`exchange_rate`），提供按币种与业务日期解析汇率的 Feign 契约；
   - 升级 `PurchaseOrder` 支持多币种、含税/未税计算与汇率快照锁定，建立采购附加费用单（`purchase_cost_charge`）与分摊落账明细，并在 `ReceiveOrderService.confirm` 固化单位到仓成本透传至 `waves-inventory`；
   - 建立采购事后价差调账单（`purchase_price_adjustment`）与已过账附加费红冲机制，同事务通过 Outbox 扇出更新存货成本与往来结算明细。
2. **基于 CQRS 的移动加权平均存货成本与不可篡改审计引擎（`waves-inventory` + 衔接 `waves-transfer` / `waves-logistics`）**：
   - 按 `(warehouseCode, skuCode)` 建立 **移动加权平均（Moving Weighted Average, WAC）** 存货成本核算引擎，采用 **CQRS 架构**：
     - **写侧（Write Side）**：append-only 不可变成本凭证流 `inventory_cost_ledger` 为唯一事实源；
     - **读侧（Read / Projection Side）**：物化实时均价快照 `inventory_cost_snapshot`、多版本价格快照时间线 `inventory_cost_price_snapshot`（按 `projection_epoch` + `snapshot_version` 留存）、月结期末快照 `inventory_cost_period_snapshot` 与成本差异台账 `cost_variance_entry`；
     - **审计侧（Audit Side）**：独立 append-only 的 `inventory_cost_audit_log`（含前后快照 JSON、操作人、`traceId` 与 SHA-256 哈希链防篡改校验）。
   - 完整打通采购入库、销售出库、采购退货、盘盈盘亏、调拨在途成本转移与多包裹头程运费资本化；
   - 重点提供**红冲蓝减对存货价格快照的两态修改能力**（当期按在库留存比例分摊/触底差异保护 vs 未关账期间 CQRS 事件重放生成新 `projection_epoch` 快照时间线与自动生成历史 COGS 差额）。
3. **结算增强闭环（`waves-settlement` + `waves-task`）**：
   - 严格实行同结算单单币种核算与收付款汇兑损益（`fxGainLossBase`）沉淀；
   - 落地往来方账期主数据（`counterparty_credit_term`）与到期日/超期账龄统计；
   - 落地对账单（`reconciliation_statement`）与差异核销（`reconciliation_discrepancy`）全生命周期；
   - 复用 `waves-task` 声明式 `@SheetModel` / `ExportBinding` 框架交付 4 组异步财务报表导出 + 单张对账单 3-Sheet 异步导出（由 `waves-settlement` 提供 `export-view` JSON 视图，`waves-task` 统一渲染 `.xlsx`）。

### 1.2 全链路单向无环架构图

```mermaid
flowchart TB
    subgraph Base["基础数据域 waves-base :8084"]
        DICT["数据字典: CURRENCY / COST_ITEM_TYPE"]
        RATE["汇率主数据: exchange_rate"]
    end

    subgraph Purchase["采购与成本归集域 waves-purchase :8085"]
        PO["PurchaseOrder: 原币 / 汇率 / 含税未税"]
        CHG["PurchaseCostCharge: 附加费归集与分摊"]
        ADJ["PurchasePriceAdjustment: 价差红冲蓝补"]
        RO["ReceiveOrder / PurchaseReturn"]
        POUT["Outbox: Inbound/Return/PurchaseCostAdjusted / SettlementAdjustmentRequested"]
        PO --> RO
        CHG --> RO
        RO --> POUT
        CHG --> POUT
        ADJ --> POUT
    end

    subgraph LogisticsTransfer["物流与调拨域 waves-logistics :8088 / waves-transfer :8087"]
        TO["TransferFulfillment: 交运带 shipmentCode 调出"]
        MPS["MultiPackageShipment: 签收含 freight / currency"]
        LOUT["Outbox: ShipmentCompleted / FreightSettlement / TransferCompleted"]
        TO --> MPS --> LOUT
    end

    subgraph InventoryCQRS["存货成本与审计域 waves-inventory :8086 (CQRS)"]
        CMD["Write Side: InventoryCostCommandHandler"]
        LEDGER["inventory_cost_ledger (Append-Only 唯一事实源)"]
        TRANSIT["transfer_in_transit_cost (在途成本)"]
        VAR["cost_variance_entry (成本差异台账)"]
        AUDIT["Audit Side: inventory_cost_audit_log (SHA-256 链)"]
        PROJ["Read Side: Projector & ProjectionRebuilder"]
        SNAP["inventory_cost_snapshot (实时均价)"]
        PSNAP["inventory_cost_price_snapshot (多 Epoch 价格快照线)"]
        PERIOD["cost_accounting_period / period_snapshot (月结冻结)"]
        IOUT["Outbox: InventoryCostChanged"]

        CMD --> LEDGER
        CMD --> TRANSIT
        CMD --> VAR
        CMD --> AUDIT
        CMD --> PROJ
        PROJ --> SNAP
        PROJ --> PSNAP
        PROJ --> PERIOD
        CMD --> IOUT
    end

    subgraph Settlement["财务结算域 waves-settlement :8083"]
        SITEM["settlement_item (同池单币种 + 原币/本位币)"]
        SORDER["settlement_order (账期到期日 / 乐观锁)"]
        PAY["payment (实付汇率 + 汇兑损益 fxGainLossBase)"]
        TERM["counterparty_credit_term (往来账期与账龄)"]
        RECON["reconciliation_statement / discrepancy (对账与核销)"]
        SITEM --> SORDER --> PAY
        TERM --> SORDER
        SORDER --> RECON
    end

    subgraph Task["异步报表域 waves-task :8091"]
        EXP["声明式导出: 结算单 / 明细 / 账龄 / 存货成本流水"]
    end

    PO -. "Feign 汇率" .-> RATE
    RO -. "Feign 入退库透传成本" .-> CMD
    TO -. "Feign 部分确认传 shipmentCode" .-> CMD
    LOUT -->|"Kafka: ShipmentCompleted / TransferCompleted"| CMD
    POUT -->|"Kafka: PurchaseCostAdjusted"| CMD
    POUT -->|"Kafka: 结算与调账请求"| SITEM
    LOUT -->|"Kafka: ShipmentFreightSettlementRequested"| SITEM
    SORDER -. "Feign 基准汇率" .-> RATE
    EXP -. "网关 REST 拉取导出行" .-> SORDER
    EXP -. "网关 REST 拉取导出行" .-> LEDGER
```

### 1.3 关键架构边界决策（7 条硬原则）

1. **严格单向无环事件流，严禁 `settlement -> purchase -> settlement` 循环依赖**：
   - 采购单价差、发票红冲蓝补、滞后附加费用均从源业务域 `waves-purchase` 发起，同事务写 Outbox 扇出至 `waves-inventory`（`PurchaseCostAdjusted`）与 `waves-settlement`（`SettlementAdjustmentRequested`）；
   - 在对账单核销中仅涉及财务内部金额调账（如抹零、服务费折让）时，在 `waves-settlement` 本地闭环生成 `SettlementSourceType.MANUAL_ADJUSTMENT` 明细，不回写 `waves-purchase` 或 `waves-inventory`。
2. **本位币统一核算 + 单据汇率快照锁定**：
   - 全仓存货成本台账统一以本位币（配置项 `waves.finance.base-currency`，默认 `CNY`）入账，消灭同一仓库同一 SKU 因多币种混算导致的加权分母失真；
   - 金额统一 `NUMERIC(19, 4)`、单位成本与汇率统一 `NUMERIC(19, 6)`、中间运算统一 `RoundingMode.HALF_UP`；
   - 采购单、收货单、运单、结算明细在业务确认瞬间固化 `exchangeRate` 快照，不受后续基础数据汇率修改影响。
3. **会计准则含税 / 未税分界**：
   - 采购可抵扣进项税不计入存货成本：存货成本入账口径为 **本位币未税货款 + 可资本化附加费用（`capitalizable = true`）**；
   - 供应商应付结算明细（`SettlementItem`）以 **原币含税总金额** 生成与付款核销；
   - 不可抵扣税费（如不可抵扣进口关税 `CUSTOMS_DUTY`、头程运费 `FREIGHT`、货运保险 `INSURANCE`）通过 `purchase_cost_charge(capitalizable = true)` 或头程运费分摊计入存货成本；
   - 历史默认兼容：`currencyCode = "CNY"`、`exchangeRate = 1.000000`、`taxIncluded = false`、`taxRate = 0.0000`，老接口不传新字段时行为与现有全量集成/单元测试 100% 兼容。
4. **在库计价基数 vs 调拨在途成本分离**：
   - 仓内移动加权平均数量基数为 `onHandQty = availableQty + lockedQty + unavailableQty`；
   - 销售履约锁库（`ORDER_LOCK`）、取消解锁（`ORDER_UNLOCK`）、质检冻结/释放（`QUALITY_HOLD` / `QUALITY_RELEASE`）仅改变仓内物理桶分布，**不改变 `onHandQty` 与总成本**，因此不生成成本重算变动；
   - 调拨出库扣减源仓后，货物进入目的仓 `inTransitQty`，对应货物价值转移至 `transfer_in_transit_cost` 挂账；待 `ShipmentCompleted` 签收转可用时，连同多包裹货件的头程运费一并按本位币资本化入目的仓均价，确保「源仓扣减 + 在途转移 + 头程运费 = 目的仓入账」全局价值守恒。
5. **CQRS + Append-Only 凭证铁律**：
   - `inventory_cost_ledger` 与 `inventory_cost_audit_log` 永久只增不改、不物理删除；
   - 一切对存货价格快照的修改（红冲、蓝减、蓝补、人工重估、未关账重放）必须由显式命令写入新凭证与新审计记录后，驱动读侧生成新版本或新 `projection_epoch` 价格快照。
6. **防负存货成本与清仓零尾差不变量**：
   - 正常销售/调拨/盘亏出库将库存扣减至 `onHandQty == 0` 时，必须**整额结转残余总成本**（`outCostBase = totalCostBefore`），使 `totalCostAfter = 0.0000` 并保留最近一次有效均价供参考，彻底消除 `0` 库存残留 `0.0001` 元尾差；
   - 红冲/蓝减导致拟扣减金额超过当前在库可吸收额度或 `onHandQty == 0` 时，绝不允许产生负单价或「数量为 0 但金额非 0」的脏快照，超额/空仓差额自动路由至 `cost_variance_entry`。
7. **会计期间关账冻结边界**：
   - 会计期间（`YYYY-MM`）一旦处于 `CLOSED`，该期期末价格快照与期内流水即被永久冻结；
   - 对已关账期间业务单据发起的红冲/蓝减，系统强校验拒绝 `RETROACTIVE_REPLAY` 历史重放，强制采用当期调整模式（`PROSPECTIVE_CURRENT`）在当前 `OPEN` 期间消化或入差异科目，完全符合企业会计准则与审计要求。

---

## 2. 现状盘点（2026-12-13 `main` `f45ad6b` 实测）

| 模块 / 组件 | 当前代码现状 | 本站需补齐与改造的内容 |
|---|---|---|
| `waves-base` & `clients/base-client` | 已完成 `Dict`（含 `CURRENCY`、`COST_ITEM_TYPE` 字典）与 `Shop` CRUD（`V1–V3`）；尚无汇率实体与接口 | 新增 `V4__exchange_rate.sql`（双 Profile 预置常用币种汇率种子）与 `ExchangeRateController`；`clients/base-client` 新增 `BaseExchangeRateFeignClient` |
| `waves-purchase` | `PurchaseOrder` 仅有 `unitPrice` / `totalAmount`；`ReceiveOrderService.confirm` 按 `PO` 原单价发 `PurchaseInboundSettlementRequested`；`PurchaseReturnService.confirm` 发负数 `PurchaseReturnSettlementRequested`；已开启 Outbox（`V1–V2`） | `V3__purchase_cost_and_adjustments.sql`：扩展 `PO` / `RO` / `PR` 多币种与含税未税字段；新增 `purchase_cost_charge`、`purchase_cost_charge_allocation`、`purchase_price_adjustment`、`purchase_price_adjustment_item`；实现费用分摊、成本透传与价差调账 Outbox（`PurchaseCostAdjusted` / `SettlementAdjustmentRequested`） |
| `clients/inventory-client` | `InboundOrderItemDto` / `OutboundOrderItemDto` 仅有 `(skuCode, quantity)`；`ConfirmPartialRequest` 仅有 `items` | 向后兼容扩展可空成本与关联单据字段（`unitCostBase`、`totalCostBase`、`currencyCode`、`exchangeRate`、`shipmentCode`、`destinationWarehouseCode`），默认 `null` 不破坏老调用方与契约测试 |
| `waves-inventory` | `Inventory` 维护四量，`InventoryTransaction` 仅记数量；**已有历史小瑕疵**：`OutboundOrderService.confirm`（L190–191）将 `OutboundSourceType.PURCHASE_RETURN` 记为 `InventoryTxType.TRANSFER_OUT`；已启用 Outbox 与 DLT（`V1–V6`） | 修正 `OutboundOrderService` 按 `PURCHASE_RETURN` 区分退货出库枚举（`InventoryTxType.PURCHASE_RETURN_OUT`）；新增 `V7__inventory_cost_cqrs_tables.sql`（9 张表 + 出入库成本列）；实现 WAC 引擎、CQRS 写/读/重放、红冲蓝减价格快照修改、在途资本化、月结关账与不可篡改 SHA-256 审计链 |
| `waves-transfer` | `TransferEventCommandExecutor.applyOrderDispatched` 调 `confirmPartialOutboundOrder` 时仅传 `items`；`TransferOrder.applyDelivered` 生产 `TransferCompleted`（含 `fromWarehouseCode`、`toWarehouseCode`、`items`，尚无消费方） | `applyOrderDispatched` 传出 `shipmentCode` 与 `destinationWarehouseCode`，打通调拨在途成本精准挂载；由 `waves-inventory` 消费 `TransferCompleted` 做在途成本完结核销检查 |
| `waves-logistics` | `ShipmentService.complete` 发 `ShipmentFreightSettlementRequested`；`MultiPackageShipmentService.deliverBox` 发 `ShipmentCompleted` 时未带 `freight` 且**未发** `ShipmentFreightSettlementRequested` | 扩展 `MultiPackageShipment` / `Shipment` 携带 `currencyCode`（默认 `CNY`）；`MultiPackageShipmentService.deliverBox` 全部签收时一并发布 `ShipmentFreightSettlementRequested`（头程运费结算）并在 `ShipmentCompletedPayload` 透传 `freight` 与 `currencyCode` |
| `waves-settlement` | 已有 `SettlementOrder` / `SettlementItem` / `Payment`（`V1–V2`）；`SettlementOrder` 无 `@Version` 与 `currencyCode` / `dueDate`；`Payment` 无汇兑损益；缺少账期与对账单 | `V3__settlement_currency_terms_and_reconciliation.sql`：补齐币种/汇率/本位币/汇兑损益/`@Version`；新增 `counterparty_credit_term`、`reconciliation_statement`、`reconciliation_discrepancy`；消费 `SettlementAdjustmentRequested`；提供账龄分析与对账单导出 |
| `waves-task` | 已落地 `@SheetModel` / `@SheetField` / `ExportBinding` 框架，当前仅注册 `importer.goods.sku` | 新增 4 组 `ExportBinding` + `@SheetModel`（`exporter.settlement.orders`、`exporter.settlement.items`、`exporter.settlement.aging`、`exporter.inventory.cost-ledger`）复用现有网关导出管道 |
| `waves-gateway` & `ops` & `waves-test` & `waves-frontend` | 网关共 43 条路由；`waves-test` 含 12 组集成测试 + 3 组 `db-smoke`（11 库） | 网关新增 3 条路由（43 -> 46 条）；`waves-purchase` / `waves-settlement` Compose 接入 `waves-base`；同步 `application-db.properties` DLT 清单与前端 `ops.ts`；新增财务前端工作台与 `FinanceCostAndSettlementE2ETest` |

---

## 3. 汇率底座与采购成本构成核算（`waves-base`、`waves-purchase`）

### 3.1 `waves-base` 汇率主数据（`V4__exchange_rate.sql`）

为保证采购、物流与结算跨服务采用统一的汇率事实源，在 `waves-base` 新增汇率主数据能力：

- **表结构 `exchange_rate`**：
  - `id BIGSERIAL PRIMARY KEY`
  - `from_currency VARCHAR(16) NOT NULL`（必须命中 `CURRENCY` 字典且大写标准化）
  - `to_currency VARCHAR(16) NOT NULL`（默认支持 `CNY` 等本位币）
  - `rate NUMERIC(19, 6) NOT NULL`（严格 `> 0`，表示 `1 unit of from_currency = rate units of to_currency`）
  - `effective_date DATE NOT NULL`
  - `source VARCHAR(32) NOT NULL DEFAULT 'MANUAL'`（`SYSTEM_SEED` / `MANUAL`）
  - `remark VARCHAR(255) NULL`
  - `status INTEGER NOT NULL DEFAULT 1`（`1=启用`, `0=停用`）
  - `version BIGINT NOT NULL DEFAULT 0`
  - `created_at TIMESTAMP NOT NULL`, `updated_at TIMESTAMP NOT NULL`
  - 唯一约束：`uk_exchange_rate_pair_date (from_currency, to_currency, effective_date)`；辅助索引：`idx_exchange_rate_lookup (from_currency, to_currency, status, effective_date DESC)`。
- **双 Profile 预置种子**：
  - `V4__exchange_rate.sql` 与 `in-memory` 启动种子器（扩展 `BuiltinDictSeeder` 或新增 `BuiltinExchangeRateSeeder`）幂等预置 `2026-01-01` 起生效的基准汇率（`CNY->CNY=1.000000`, `USD->CNY=7.200000`, `EUR->CNY=7.850000`, `GBP->CNY=9.150000`, `JPY->CNY=0.048000`, `CAD->CNY=5.250000`, `AUD->CNY=4.700000`）。
- **汇率解析规则（`resolveRate(from, to, asOfDate)`）**：
  1. 若 `from == to`，直接返回 `1.000000`（不查库）；
  2. 查询 `from_currency = from AND to_currency = to AND status = 1 AND effective_date <= asOfDate ORDER BY effective_date DESC LIMIT 1`；
  3. 若无直接正向汇率，尝试反向 `to -> from` 计算 `1 / reverseRate`（`scale = 6, HALF_UP`）；仍无则抛出 `BusinessException.EXCHANGE_RATE_NOT_FOUND (9108)`。
- **`clients/base-client` 新增契约**：
  - `BaseExchangeRateFeignClient` 提供 `GET /api/base/exchange-rates/resolve?from=...&to=...&asOf=...`，供 `waves-purchase`、`waves-settlement`、`waves-inventory`（头程外币运费折算）调用，支持 `waves.base.validation.enabled` 测试隔离开关与 60s 短 TTL 本地缓存。

### 3.2 `waves-purchase` 多币种、含税/未税与到仓成本分摊（`V3__purchase_cost_and_adjustments.sql`）

#### A. 采购单含税 / 未税与本位币模型

扩展 `purchase_order` 与 `purchase_order_item`：
- `purchase_order` 新增：`currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY'`、`exchange_rate NUMERIC(19, 6) NOT NULL DEFAULT 1.000000`、`tax_included BOOLEAN NOT NULL DEFAULT FALSE`、`tax_rate NUMERIC(7, 4) NOT NULL DEFAULT 0.0000`（如 `0.1300` 表示 13%）、`goods_amount_excl_tax NUMERIC(19, 4) NOT NULL DEFAULT 0`、`tax_amount NUMERIC(19, 4) NOT NULL DEFAULT 0`、`extra_cost_total_base NUMERIC(19, 4) NOT NULL DEFAULT 0`（已过账可资本化附加费本位币汇总）。
- `purchase_order_item` 新增：`unit_price_excl_tax NUMERIC(19, 4) NOT NULL DEFAULT 0`、`unit_tax_amount NUMERIC(19, 4) NOT NULL DEFAULT 0`、`allocated_extra_cost_base NUMERIC(19, 4) NOT NULL DEFAULT 0`、`landed_unit_cost_base NUMERIC(19, 6) NOT NULL DEFAULT 0`。

**含税 / 未税精确换算规则**：
- 若 `taxIncluded == true`（录入单价 `unitPrice` 为含税单价）：
  - 行含税总额 `lineGross = round_4(unitPrice * quantity)`；
  - 行未税总额 `lineExcl = round_4(lineGross / (1 + taxRate))`；
  - 行税额 `lineTax = lineGross - lineExcl`；
  - 未税参考单价 `unitPriceExclTax = round_4(lineExcl / quantity)`。
- 若 `taxIncluded == false`（录入单价 `unitPrice` 为未税单价，兼容老数据 `taxRate = 0`）：
  - `unitPriceExclTax = unitPrice`；
  - 行未税总额 `lineExcl = round_4(unitPrice * quantity)`；
  - 行税额 `lineTax = round_4(lineExcl * taxRate)`；
  - 行含税总额 `lineGross = lineExcl + lineTax`；
  - 整单 `purchase_order.total_amount = sum(lineGross)`（保留「应付原币含税总额」语义）。

#### B. 采购附加费用归集与分摊（`purchase_cost_charge`）

用于记录与采购单或收货单关联的附加费用（如采购头程运费、清关关税、货运保险、包装杂费等）：
- **主表 `purchase_cost_charge`**：
  - `charge_code VARCHAR(64) NOT NULL UNIQUE`
  - `purchase_order_code VARCHAR(64) NOT NULL`
  - `receive_order_code VARCHAR(64) NULL`（可空：收货前分摊挂 PO，收货后补录关联具体 RO）
  - `cost_item_type VARCHAR(32) NOT NULL`（校验 `COST_ITEM_TYPE` 字典，如 `FREIGHT`、`CUSTOMS_DUTY`、`INSURANCE`、`OTHER`）
  - `allocation_method VARCHAR(32) NOT NULL`（`BY_AMOUNT` 按未税货款 / `BY_QUANTITY` 按数量 / `BY_WEIGHT` 按权重）
  - `capitalizable BOOLEAN NOT NULL DEFAULT TRUE`（`true` 计入存货到仓成本；`false` 仅进往来费用结算，不进存货均价）
  - `currency_code VARCHAR(16) NOT NULL`、`exchange_rate NUMERIC(19, 6) NOT NULL`
  - `amount NUMERIC(19, 4) NOT NULL`、`amount_base NUMERIC(19, 4) NOT NULL`
  - `counterparty_type VARCHAR(32) NOT NULL`（`SUPPLIER` / `LOGISTICS`）、`counterparty_code VARCHAR(64) NOT NULL`
  - `generate_settlement BOOLEAN NOT NULL DEFAULT TRUE`
  - `status VARCHAR(32) NOT NULL`（`DRAFT` / `POSTED` / `REVERSED`）、`reversed_charge_code VARCHAR(64) NULL`、`reason VARCHAR(255) NULL`、`operator_id VARCHAR(64) NULL`、`posted_at TIMESTAMP NULL`、`version BIGINT NOT NULL DEFAULT 0`
- **分摊明细表 `purchase_cost_charge_allocation`**：
  - `charge_id BIGINT FK`、`sku_code VARCHAR(64)`、`weight_basis NUMERIC(19, 4)`、`allocated_amount_base NUMERIC(19, 4)`。
- **纯函数 `PurchaseCostAllocator`（零尾差分配）**：
  - 按每行权重 $w_i$ 分配本位币总费用 $A$：前 $n-1$ 行取 $\text{alloc}_i = \text{round}_4(A \times w_i / \sum w_k)$，最后一行（或最大权重行）取 $\text{alloc}_n = A - \sum_{i=1}^{n-1} \text{alloc}_i$，严格保证 $\sum \text{alloc}_i \equiv A$。

#### C. 收货单成本固化与跨服务透传（`ReceiveOrderService.confirm`）

扩展 `receive_order_item` 表新增：`unit_goods_cost_base NUMERIC(19, 6)`、`unit_extra_cost_base NUMERIC(19, 6)`、`unit_landed_cost_base NUMERIC(19, 6)`、`total_cost_base NUMERIC(19, 4)`、`currency_code VARCHAR(16)`、`exchange_rate NUMERIC(19, 6)`。

在 `ReceiveOrderService.confirm` 中：
1. 若 `PO` 在创建/确认后补充过 `POSTED` 且 `capitalizable = true` 的费用分摊，计算每个 PO 行当前到仓单位成本：`unitLandedCostBase = (poItemExclTaxBase + allocatedExtraCostBase) / poItem.quantity`（`scale = 6`）；
2. 若单张收货单合并了多张 PO 的同一 `skuCode`，按数量加权汇聚成本后计算本次入库行总成本 `totalCostBase = sum(lineCostBase)` 与加权入库单价 `unitCostBase = round_6(totalCostBase / totalQty)`，填入扩展后的 `InboundOrderItemDto` 调用 `inventoryFeignClient.createInboundOrder` 与 `confirmInboundOrder`；
3. 发布 `PurchaseInboundSettlementRequested` 时，`SettlementItemPayload` 透传原币 `currencyCode`、锁定汇率 `exchangeRate` 与本位币金额 `amountBase`（按含税货款计算）。

### 3.3 采购事后价差调账与费用红冲（驱动存货红冲蓝减的业务源头）

现实业务中常在收货入库后发生供应商降价折让、发票价差更正、或补录/红冲清关运费。为此在 `waves-purchase` 新增：

- **主表 `purchase_price_adjustment`**：
  - `adjustment_code VARCHAR(64) NOT NULL UNIQUE`
  - `purchase_order_code VARCHAR(64) NOT NULL`
  - `receive_order_code VARCHAR(64) NOT NULL`（关联已 `CONFIRMED` 收货单）
  - `warehouse_code VARCHAR(64) NOT NULL`（取自关联收货单）
  - `adjustment_type VARCHAR(32) NOT NULL`（`RED_REVERSAL` 红冲 / `BLUE_DEDUCTION` 蓝减 / `BLUE_SUPPLEMENT` 蓝补）
  - `snapshot_mode VARCHAR(32) NOT NULL DEFAULT 'PROSPECTIVE_CURRENT'`（`PROSPECTIVE_CURRENT` 当期分摊 / `RETROACTIVE_REPLAY` 未关账重放）
  - `adjust_settlement BOOLEAN NOT NULL DEFAULT TRUE`（是否同步调整供应商应付）
  - `currency_code VARCHAR(16) NOT NULL`、`exchange_rate NUMERIC(19, 6) NOT NULL`
  - `total_delta_amount NUMERIC(19, 4) NOT NULL`（原币含税调账额，红冲/蓝减为负、蓝补为正）
  - `total_delta_cost_base NUMERIC(19, 4) NOT NULL`（本位币未税存货成本调账额）
  - `reason_code VARCHAR(64) NOT NULL`、`reason_detail VARCHAR(500) NOT NULL`、`status VARCHAR(32) NOT NULL`（`DRAFT` / `POSTED` / `CANCELLED`）、`operator_id VARCHAR(64)`、`posted_at TIMESTAMP`、`version BIGINT`
- **明细表 `purchase_price_adjustment_item`**：
  - `adjustment_id BIGINT FK`、`sku_code VARCHAR(64)`、`original_qty INT NOT NULL`、`adjust_qty INT NOT NULL DEFAULT 0`（蓝减/蓝补为 `0`；全量红冲为 `-original_qty`）、`delta_unit_price NUMERIC(19, 4) NULL`、`delta_amount NUMERIC(19, 4) NOT NULL`、`delta_cost_base NUMERIC(19, 4) NOT NULL`。
- **过账 Outbox 扇出（同事务提交）**：
  1. 按 `(warehouseCode, skuCode)` 发布 `PurchaseCostAdjusted`（Kafka Key = `"$warehouseCode:$skuCode"`），携带 `adjustmentCode`、`sourceInboundCode = "IB-${receiveOrderCode}"`、`adjustmentType`、`snapshotMode`、`originalBatchQty`、`deltaQty`、`deltaCostBase`、`reasonCode`、`reasonDetail`、`operatorId`；
  2. 若 `adjustSettlement == true`，发布 `SettlementAdjustmentRequested`（Kafka Key = `adjustmentCode`），`SettlementItemService` 幂等落库一条对应正/负结算明细，供后续对账单与结算单核销。
- **事后附加费用补录与红冲**：
  - 若 `PurchaseCostCharge` 在 `receiveOrderCode` 已确认后过账，或财务对已过账 `PurchaseCostCharge` 发起红冲（生成反向 `status=POSTED` 的红字费用单并置原单 `REVERSED`）：
  - 同事务通过 Outbox 对 `capitalizable == true` 的行发 `PurchaseCostAdjusted`（`BLUE_SUPPLEMENT` 或 `BLUE_DEDUCTION`）；对 `generateSettlement == true` 的费用发 `SettlementAdjustmentRequested`。
- **采购退货成本透传**：
  - `PurchaseReturnService.confirm` 将退货单行单价按采购单币种/汇率/含税标志折算为**本位币未税退货单价 `unitCostBase`**，经扩展后的 `OutboundOrderItemDto` 透传至 `waves-inventory` `PURCHASE_RETURN` 出库单。

---

## 4. 仓库存货成本计算引擎——CQRS、移动加权平均、红冲蓝减与不可篡改审计（`waves-inventory`）

本章围绕用户核心要求（**移动加权平均 + CQRS + 红冲蓝减对存货价格快照的修改 + 修改和调整必须可被审计**）做完整工程设计。

### 4.1 CQRS 总体分层架构

```mermaid
flowchart LR
    subgraph Commands["Command 输入边界"]
        C1["出入库单自动成本命令: Inbound / Outbound / Return / Transfer"]
        C2["Kafka 异步成本命令: PurchaseCostAdjusted / ShipmentCompleted"]
        C3["人工运维命令: 红冲 / 蓝减 / 蓝补 / 重估 / 重放 / 关账"]
    end

    subgraph WriteSide["Write Side (强一致性命令处理器 + (warehouseCode, skuCode) 串行锁)"]
        H["InventoryCostCommandHandler"]
        L["inventory_cost_ledger (Append-Only 凭证存储)"]
        T["transfer_in_transit_cost (调拨在途成本)"]
        ADJ_T["inventory_cost_adjustment (调整单主表)"]
        VAR_T["cost_variance_entry (成本差异分摊与触底台账)"]
        H --> L
        H --> T
        H --> ADJ_T
        H --> VAR_T
    end

    subgraph AuditSide["Audit Side (不可篡改审计子系统)"]
        AUD_S["InventoryCostAuditService"]
        AUD_T["inventory_cost_audit_log (Append-Only + SHA-256 链)"]
        AUD_S --> AUD_T
    end

    subgraph ReadSide["Read / Query Side (多版本物化价格快照投影)"]
        P["InventoryCostProjector / ProjectionRebuilder"]
        S1["inventory_cost_snapshot (实时均价快照)"]
        S2["inventory_cost_price_snapshot (多 Epoch 价格快照时间线)"]
        S3["inventory_cost_period_snapshot (月结冻结快照)"]
        P --> S1
        P --> S2
        P --> S3
    end

    Commands --> H
    H -->|同事务写入| AUD_S
    H -->|同步/重放投影| P
```

#### A. Write Side（命令与不可变凭证事实源）

1. **强类型命令集**：
   - `RecordInboundCostCommand`（采购入库、销退入库、调拨入库、盘盈入库）
   - `RecordOutboundCostCommand`（销售出库、调拨出库、盘亏出库）
   - `RecordPurchaseReturnCostCommand`（采购退货出库）
   - `RecordTransferOutCostCommand`（调拨部分/整单交运出库挂接在途成本）
   - `CapitalizeShipmentFreightCommand`（多包裹货件签收：释放调拨在途货物成本 + 头程运费资本化入目的仓）
   - `ApplyRedReversalCommand`（单笔凭证红冲 / 原子「红冲 + 蓝补」）
   - `ApplyBlueCostAdjustmentCommand`（蓝减 `BLUE_DEDUCTION` / 蓝补 `BLUE_SUPPLEMENT`）
   - `ApplyManualRevaluationCommand`（人工重估单位成本 / 总成本）
   - `RebuildProjectionCommand`（未关账期 CQRS 投影重放生成新 `projectionEpoch`）
   - `CloseAccountingPeriodCommand`（月结关账并固化期末价格快照）
2. **并发串行化策略**：
   - 按 `(warehouseCode, skuCode)` 粒度获取独占锁：
     - `db` profile：先对 `inventory_cost_snapshot` 行（按需首次插入占位行）执行 `SELECT ... FOR UPDATE` 悲观行锁 + `@Version` 乐观锁；
     - `in-memory` profile：使用既有 `AggregateLockRegistry.withCodeLock("COST:$warehouseCode:$skuCode")`；
   - 保证同一仓库同一 SKU 的成本计算、凭证号 `ledger_seq`（严格递增 `1, 2, 3...`）、快照更新与审计哈希链串行无竞态。
3. **不可变成本凭证流 `inventory_cost_ledger`**（Event Store）：
   - `id BIGSERIAL PK`, `ledger_code VARCHAR(64) UNIQUE`, `warehouse_code`, `sku_code`, `ledger_seq BIGINT NOT NULL`, `period_key VARCHAR(7) NOT NULL`（如 `2026-12`）, `idempotency_key VARCHAR(128) UNIQUE NOT NULL`, `entry_type VARCHAR(32) NOT NULL`, `source_doc_type`, `source_doc_code`, `reversal_of_ledger_id BIGINT NULL`（指向被红冲的原凭证，部分唯一索引防重复全额红冲）, `batch_adjust_code VARCHAR(64) NULL`（串联原子「红冲 + 蓝补」成对凭证）, `qty_delta INT NOT NULL`, `cost_delta_base NUMERIC(19,4) NOT NULL`, `unit_cost_applied NUMERIC(19,6) NOT NULL`, `currency_code`, `exchange_rate`, `original_amount NUMERIC(19,4)`, `occurred_at TIMESTAMP NOT NULL`, `created_by VARCHAR(64)`。

#### B. Read / Query Side（物化实时快照与多版本价格快照时间线）

1. **`inventory_cost_snapshot`（当前实时查询快照）**：
   - 按 `(warehouse_code, sku_code)` 唯一建表；
   - 字段：`on_hand_qty INT`, `total_cost_base NUMERIC(19,4)`, `moving_avg_unit_cost NUMERIC(19,6)`, `last_ledger_seq BIGINT`, `snapshot_version BIGINT`, `projection_epoch BIGINT`, `last_cost_change_at TIMESTAMP`, `version BIGINT (@Version)`；
   - 每次写入新凭证同事务内实时投影，确保高频出库与查询 API 复杂度为 $O(1)$。
2. **`inventory_cost_price_snapshot`（存货价格快照版本时间线）**：
   - 每次影响存货均价/总成本的凭证落账或 CQRS 投影重放时追加新行（**绝不覆写旧行**）：
   - 字段：`warehouse_code`, `sku_code`, `projection_epoch BIGINT NOT NULL DEFAULT 1`, `snapshot_version BIGINT NOT NULL`, `ledger_seq BIGINT NOT NULL`, `ledger_id BIGINT NOT NULL`, `effective_at TIMESTAMP NOT NULL`, `change_type VARCHAR(32) NOT NULL`, `qty_before INT`, `qty_after INT`, `total_cost_before NUMERIC(19,4)`, `total_cost_after NUMERIC(19,4)`, `unit_cost_before NUMERIC(19,6)`, `unit_cost_after NUMERIC(19,6)`, `is_active BOOLEAN NOT NULL DEFAULT TRUE`, `superseded_by_epoch BIGINT NULL`, `adjustment_code VARCHAR(64) NULL`, `audit_code VARCHAR(64) NOT NULL`；
   - 唯一约束：`UNIQUE (warehouse_code, sku_code, projection_epoch, snapshot_version)`；
   - 查询能力：支持按 `(warehouseCode, skuCode, asOfTime)` 做任意历史时点价格查询（Time-Travel Query），并支持对 `epoch A` 与 `epoch B` 或任意相邻 `snapshotVersion` 发起价格快照 Diff 对比。
3. **`inventory_cost_period_snapshot`（会计期间期末冻结快照）**：
   - 关账时固化每仓每 SKU 的期末 `on_hand_qty`、`total_cost_base`、`moving_avg_unit_cost`、`last_ledger_seq`、`projection_epoch`，既是财务资产负债表存货余额对账基线，也是后续 CQRS 事件重放的**固定 Checkpoint**。
4. **`cost_variance_entry`（成本差异台账）**：
   - 承载一切不能直接消化进当前在库快照的差异额（零库存蓝减/蓝补、部分已出库比例分摊差额、防负成本触底保护差额、采购退货价差、追溯重放历史 COGS 调整额），确保「入库总投入 = 在库余额 + 累计出库结转 + 累计差异净额」会计恒等式永不破坏。

#### C. Audit Side（不可篡改审计子系统）

- **`inventory_cost_audit_log`**：所有写入与读侧重放/关账命令在**同一本地事务**内由 `InventoryCostAuditService` 追加记录：
  - `audit_code VARCHAR(64) UNIQUE NOT NULL`
  - `warehouse_code`, `sku_code`
  - `action_type VARCHAR(32) NOT NULL`（`COST_POSTED` / `RED_REVERSAL` / `BLUE_DEDUCTION` / `BLUE_SUPPLEMENT` / `MANUAL_REVALUATION` / `PROJECTION_REBUILT` / `PERIOD_CLOSED`）
  - `adjustment_code VARCHAR(64) NULL`, `ledger_id BIGINT NULL`, `source_doc_type VARCHAR(32)`, `source_doc_code VARCHAR(64)`
  - `before_snapshot_json TEXT NOT NULL`（精确记录调整前 `onHandQty`, `totalCostBase`, `movingAvgUnitCost`, `snapshotVersion`, `projectionEpoch`）
  - `after_snapshot_json TEXT NOT NULL`（精确记录调整后同类字段）
  - `delta_qty INT NOT NULL`, `delta_cost_base NUMERIC(19,4) NOT NULL`, `variance_amount_base NUMERIC(19,4) NOT NULL DEFAULT 0`
  - `reason_code VARCHAR(64) NOT NULL`, `reason_detail VARCHAR(500) NOT NULL`
  - `operator_id VARCHAR(64) NOT NULL`（取 `AuthContextHolder.currentUserCode() ?: "SYSTEM"`）、`operator_name VARCHAR(128) NULL`
  - `trace_id VARCHAR(64) NULL`（取当前 OTel / MDC `traceId`，实现审计记录与 Tempo/Loki 日志一键跳转）
  - `prev_hash VARCHAR(64) NOT NULL`、`record_hash VARCHAR(64) NOT NULL`：
    - 在 `(warehouse_code, sku_code)` 串行锁内读取上一条审计记录的 `record_hash`（首条为 `"GENESIS"`），计算 `SHA-256(prev_hash | audit_code | warehouse_code | sku_code | action_type | before_snapshot_json | after_snapshot_json | delta_qty | delta_cost_base | reason_code | operator_id | created_at)`；
    - 暴露运维/审计验签端点 `GET /api/inventory/cost/audits/verify-chain?warehouseCode=...&skuCode=...`，逐条重算哈希校验是否发生过绕过应用的 SQL 直改篡改。

---

### 4.2 移动加权平均（Moving Weighted Average）全场景计算规则

设操作前某 `(warehouseCode, skuCode)` 实时状态为 $(Q_0, C_0, P_0)$，单价精度 `6` 位小数，金额精度 `4` 位小数，统一 `RoundingMode.HALF_UP`：

| 业务场景 | 触发位置 | 数量变换 $\Delta Q$ | 成本变换与均价公式 | 特殊边界与差异处理 |
|---|---|---|---|---|
| **1. 采购入库** | `InboundOrderService.confirm` (`PURCHASE_RECEIVE`) | $+q$ | $Q_1 = Q_0 + q,\ C_1 = C_0 + c_{\text{in}},\ P_1 = \text{round}_6(C_1 / Q_1)$ | 透传入库单价 $c_{\text{in}}$ 为本位币未税货款+可资本化附加费；未传成本时回退为 `0` 并记差异告警 `MISSING_COST_BASIS` |
| **2. 销售出库** | `OutboundOrderService.confirm` (`SALES_ORDER`) | $-q$ | 若 $Q_1 > 0$：$c_{\text{out}} = \text{round}_4(P_0 \times q),\ C_1 = C_0 - c_{\text{out}},\ P_1 = \text{round}_6(C_1 / Q_1)$ | 若清仓 **$Q_1 == 0$**：**强制 $c_{\text{out}} = C_0,\ C_1 = 0$**（整额清零消尾差），$P_1 = P_0$ 保留参考 |
| **3. 采购退货出库** | `OutboundOrderService.confirm` (`PURCHASE_RETURN`) | $-q$ | 冲减退货本位币未税额 $c_{\text{ret}}$：$C_1 = C_0 - c_{\text{ret}},\ Q_1 = Q_0 - q$ | ① 若 $Q_1 == 0$：$C_1 = 0$，差额 $c_{\text{ret}} - C_0$ 入 `PURCHASE_RETURN_VARIANCE`；② 若 $Q_1 > 0$ 且 $C_0 - c_{\text{ret}} < 0$：防负保护置 $C_1 = 0$，缺口入 `PURCHASE_RETURN_VARIANCE`；③ 若同时修正 `InventoryTxType` 记为 `PURCHASE_RETURN_OUT` |
| **4. 调拨出库（源仓）** | `OutboundOrderService.confirm` / `confirmPartial` (`TRANSFER`) | $-q$ | 同销售出库按源仓 $P_0$ 结转 $c_{\text{out}}$（清仓整额结转）；同时写 `transfer_in_transit_cost` | `ConfirmPartialRequest` 携带 `shipmentCode` 与 `destinationWarehouseCode`；整单确认兜底按 `sourceCode`（调拨单号）挂账 |
| **5. 调拨签收 + 头程运费资本化（目的仓）** | `ShipmentCompletedConsumer` / `InboundOrderService.confirm` (`TRANSFER`) | $+q$ | $c_{\text{in}} = c_{\text{goods}} + c_{\text{freight}}$；$Q_1 = Q_0 + q,\ C_1 = C_0 + c_{\text{in}},\ P_1 = \text{round}_6(C_1 / Q_1)$ | 头程运费折算本位币后，按箱内各 SKU **在途货值比例**分摊（若在途货值为 0 则按数量分摊），末行吞尾差；若在途记录尚未到达（极小概率异步乱序），抛出可重试异常交 Kafka 重试 / DLT 自愈 |
| **6. 销退入库** | `InboundOrderService.confirm` (`RETURN_RECEIVE`) | $+q$ | 优先取传入退回成本；未传时按目标仓当前 $P_0$ 计算 $c_{\text{in}} = \text{round}_4(P_0 \times q)$ | 若目标仓无历史均价（$P_0 = 0$ 且未传成本），要求前端/接口提供 `unitCostBase` |
| **7. 盘盈 / 手工入库** | `InboundOrderService.confirm` (`MANUAL`) / `adjust(+)` | $+q$ | 优先取指定 `unitCostBase`，缺省回退当前 $P_0$ | `InventoryService.adjust(AVAILABLE, +delta)` 显式支持传入可选成本与原因 |
| **8. 盘亏 / 手工出库** | `OutboundOrderService.confirm` (`MANUAL`) / `adjust(-)` | $-q$ | 按当前 $P_0$ 结转（清仓整额结转） | `adjust(-delta)` 记录 `STOCK_ADJUST_OUT` 凭证与审计日志 |
| **9. 锁库 / 解锁** | `lock` / `unlock` | $\Delta Q_{\text{onHand}} = 0$ | 无成本变动 | `availableQty` 与 `lockedQty` 互转，总在库量不变 |
| **10. 质检冻结 / 释放** | `qualityHold` / `qualityRelease` | $\Delta Q_{\text{onHand}} = 0$ | 无成本变动 | `availableQty` 与 `unavailableQty` 互转，总在库量不变 |
| **11. 调拨完结对账** | `TransferCompletedConsumer` | $0$ | 无成本变动，纯核对在途台账 | 校验该调拨单下所有 `transfer_in_transit_cost` 均已转为 `CAPITALIZED`，发现滞留告警 |

---

### 4.3 红冲蓝减对存货价格快照的修改机制（核心设计）

为精确满足「红冲蓝减对存货价格快照的修改，且修改和调整必须可被审计」的要求，系统通过 **CQRS 命令 + 两种明确策略 + 多版本价格快照投影** 实现对价格快照的可控、防呆、可追溯修改。

#### A. 四种红冲蓝减调整原语

| 原语类型 | 含义与适用场景 | 数量变化 $\Delta Q$ | 金额变化 $\Delta C$ | 目标快照修改行为 |
|---|---|---|---|---|
| **1. 量价红冲 (`RED_REVERSAL`)** | 整笔或部分冲销历史入库凭证（如错录入库单价、数量或币种）；可单独执行，亦可与新正确凭证组成**原子「红冲 + 蓝补」**组合操作（共享 `batchAdjustCode`） | $\le 0$ | $\le 0$ | 按目标模式移除错账数量与金额并更新/重算价格快照 |
| **2. 蓝减 (`BLUE_DEDUCTION`)** | 仅调减存货金额（不减物理数量），用于供应商事后降价、发票折让、清关费退费、高估成本下调 | `0` | $< 0$ | 下调快照总成本并重算降低 `moving_avg_unit_cost`；超出可吸收额度进差异表 |
| **3. 蓝补 (`BLUE_SUPPLEMENT`)** | 仅调增存货金额（不加物理数量），用于滞后关税/保险/运费资本化、发票价高于暂估价 | `0` | $> 0$ | 上调快照总成本并重算升高 `moving_avg_unit_cost`（零库存时入差异表） |
| **4. 人工重估 (`MANUAL_REVALUATION`)** | 财务盘点后直接指定目标单位成本 `targetUnitCost` 或目标总成本 | `0` | `targetTotal - C0` | 自动折算为蓝补（$>0$）或蓝减（$<0$）并写入强审计 |

> **原子「红冲 + 蓝补」保护**：实际财务纠错最常见的是「原入库价 ¥120 错录，实际为 ¥100」。系统提供 `POST /api/inventory/cost/adjustments/red-reverse-and-repost` 原子接口，在**同一数据库事务与同一 `(warehouseCode, skuCode)` 锁**内连续追加 `RED_REVERSAL` + `BLUE_SUPPLEMENT/REPOST`（共享 `batchAdjustCode`），杜绝两步分开执行时中间窗口被并发出库读到 `0` 成本或错均价。

#### B. 两种快照修改策略及状态流转

```mermaid
stateDiagram-v2
    [*] --> ValidatePeriod: 提交红冲 / 蓝减 / 重估命令
    ValidatePeriod --> RejectClosed: mode == RETROACTIVE_REPLAY 且目标期间已 CLOSED
    ValidatePeriod --> ProspectiveCurrent: mode == PROSPECTIVE_CURRENT (默认主模式)
    ValidatePeriod --> RetroactiveReplay: mode == RETROACTIVE_REPLAY 且目标期间 OPEN

    state ProspectiveCurrent {
        [*] --> CheckBatchRef: 是否关联原入库批次?
        CheckBatchRef --> Proportional: 是 (PROPORTIONAL_ON_HAND)
        CheckBatchRef --> AbsorbFloor: 否 (ABSORB_ALL_WITH_FLOOR)
        Proportional --> AppendSnapshotV: 计算 alpha = min(1, Q0 / Q_orig)，吸收额改当前快照，已出库差额入 cost_variance_entry
        AbsorbFloor --> AppendSnapshotV: 若 Q0 > 0 且 C0 + dC >= 0 全额改快照，否则零值触底 + 超出进 cost_variance_entry
    }

    state RetroactiveReplay {
        [*] --> AppendReversalLedger: 写侧追加红冲/蓝减凭证 (带 effective_target_seq)
        AppendReversalLedger --> LoadCheckpoint: 读取最近已 CLOSED 期末快照作为起点
        LoadCheckpoint --> ReplayOpenPeriod: 按有效凭证序列重放未关账期全部流水
        ReplayOpenPeriod --> NewEpochSnapshots: 生成 projection_epoch + 1 全新价格快照线 (旧 Epoch 标 superseded)
        NewEpochSnapshots --> CalcCogsDelta: 自动汇总历史出库新旧 COGS 差额入 cost_variance_entry
    }

    ProspectiveCurrent --> WriteAudit: 同事务写 inventory_cost_audit_log (SHA-256 哈希链)
    RetroactiveReplay --> WriteAudit: 同事务写 inventory_cost_audit_log (SHA-256 哈希链)
    WriteAudit --> [*]
    RejectClosed --> [*]: 返回错误码 5049 (引导改用当期调整)
```

1. **模式 A · 当期即时重算模式（`PROSPECTIVE_CURRENT` —— 默认主模式，跨期唯一合法模式）**：
   - **子策略 A1 · `PROPORTIONAL_ON_HAND`（按在库留存比例分摊，适用于关联原入库批次的蓝减/红冲）**：
     - 设原入库批次数量为 $Q_{\text{orig}} > 0$，当前仓内可用结存为 $Q_0, C_0$，本次调账金额为 $\Delta C$：
       - 在库留存比例 $\alpha = \begin{cases} 0, & Q_0 \le 0 \\ \min\left(1,\ \frac{Q_0}{Q_{\text{orig}}}\right), & Q_0 > 0 \end{cases}$
       - 拟修改快照金额 $\Delta C_{\text{raw}} = \text{round}_4(\Delta C \times \alpha)$；
       - 负成本下限保护：实际改写快照金额 $\Delta C_{\text{inv}} = \max(\Delta C_{\text{raw}},\ -C_0)$；
       - 其余部分 $\Delta C_{\text{var}} = \Delta C - \Delta C_{\text{inv}}$ 写入 `cost_variance_entry(SOLD_PORTION_VARIANCE)`（若触底再拆出 `NEGATIVE_FLOOR_VARIANCE`）；
       - 更新 `inventory_cost_snapshot`（$Q_1 = Q_0 + \Delta Q,\ C_1 = C_0 + \Delta C_{\text{inv}},\ P_1 = \text{round}_6(C_1 / Q_1)$），并向 `inventory_cost_price_snapshot` 追加递增的 `snapshot_version = v + 1`。
   - **子策略 A2 · `ABSORB_ALL_WITH_FLOOR`（全额消化 + 零值触底，适用于不挂原批次的整仓蓝减/蓝补/重估）**：
     - 若 $Q_0 == 0$：$\Delta C_{\text{inv}} = 0$，全额 $\Delta C$ 计入 `cost_variance_entry(ZERO_STOCK_VARIANCE)`；
     - 若 $Q_0 > 0$ 且 $C_0 + \Delta C \ge 0$：$\Delta C_{\text{inv}} = \Delta C$，$C_1 = C_0 + \Delta C$，$P_1 = \text{round}_6(C_1 / Q_0)$；
     - 若 $Q_0 > 0$ 且 $C_0 + \Delta C < 0$：触发防负保护，$C_1 = 0, P_1 = 0$，超出部分 $C_0 + \Delta C$ 写入 `cost_variance_entry(NEGATIVE_FLOOR_VARIANCE)`。

2. **模式 B · 未关账期间 CQRS 事件重放模式（`RETROACTIVE_REPLAY` —— 修订历史价格快照线）**：
   - **前置守卫**：校验目标凭证所在会计期间 `periodKey` 必须处于 `OPEN`（若已 `CLOSED`，抛出 `COST_PERIOD_CLOSED (5049)` 拒绝重放）。
   - **CQRS 投影重放流程（`InventoryCostProjectionRebuilder`）**：
     1. Write Side 先行追加红冲/蓝减/蓝补凭证（记录 `effective_target_seq` 指向原错单序列号 `targetSeq`）及 `inventory_cost_adjustment` 调账主单；
     2. 锁定 `(warehouseCode, skuCode)`，从最近一期已 `CLOSED` 的 `inventory_cost_period_snapshot` 加载期初基线 $(Q_{\text{open}}, C_{\text{open}}, P_{\text{open}})$（若无已关账期则从 `0` 起步）；
     3. 读取该基线之后（`ledger_seq > checkpointSeq`）所有不可变成本凭证，在内存中按「原序列号升序、同 `effective_target_seq` 紧邻原凭证应用」的确定性规则重演整个未关账期移动加权平均序列；
     4. 递增 `newEpoch = currentEpoch + 1`：
        - 将 `inventory_cost_price_snapshot` 中旧 `is_active = true` 记录**仅翻标不删除**（`is_active = false, superseded_by_epoch = newEpoch`），完整保留调整前快照历史供审计对比；
        - 按重演结果批量写入 `projection_epoch = newEpoch, is_active = true` 的完整价格快照时间线，并将最终状态同步回写实时快照 `inventory_cost_snapshot`；
     5. **历史出库 COGS 差额自动核销**：重放过程中对期间内每一笔销售/调拨出库单，对比「`oldEpoch` 实际结转成本」与「`newEpoch` 应结转成本」，汇总生成一笔 `cost_variance_entry(RETROACTIVE_COGS_ADJUSTMENT)`，清晰交代「修改快照后历史销售毛利变动了多少元」。

#### C. 红冲蓝减典型场景精确数值演算表

| 演算场景 | 初始快照 $(Q_0, C_0, P_0)$ | 调整业务动作与参数 | 计算推导过程 | 调整后价格快照 & 差异台账结果 |
|---|---|---|---|---|
| **1. 正常入库 + 出库 + 清仓尾差清零** | `(0, 0.0000, 0)` | 入库 `3` 件共 `¥10.00`；先卖 `1` 件，再卖 `2` 件清仓 | 入库 $P_1 = \text{round}_6(10/3) = 3.333333$；卖 `1` 件扣 `3.3333` 剩 `6.6667`（$P_2=3.333350$）；清仓 `2` 件整额结转 `6.6667` | 最终快照 `(0, 0.0000, 3.333350)`，累计结转 `3.3333 + 6.6667 = 10.0000`，**零尾差** |
| **2. 在库未出库时的蓝减** | `(100, 10000.0000, 100.000000)` (`v=1`) | 对原 `100` 件入库单收到折让蓝减 `ΔC = -1000.0000` | $\alpha = \min(1, 100/100) = 1.0$；$\Delta C_{\text{inv}} = -1000.0000$；$C_1 = 9000.0000$ | 快照追加 `v=2`：`(100, 9000.0000, 90.000000)`；差异表 `0.0000` |
| **3. 部分已出库按留存比例蓝减** | 入库 `100 @ ¥100`；已售 `90` 件剩 `(10, 1000.0000, 100.000000)` | 收到原批次折让蓝减 `ΔC = -1500.0000`（`PROSPECTIVE_CURRENT`） | $\alpha = \min(1, 10/100) = 0.1$；$\Delta C_{\text{inv}} = -150.0000$；$\Delta C_{\text{var}} = -1350.0000$ | 快照追加 `v+1`：`(10, 850.0000, 85.000000)`；差异表记 `SOLD_PORTION_VARIANCE = -1350.0000`（完美规避 `-50` 负单价） |
| **4. 零库存下的滞后蓝补** | 原 `50` 件已售空，当前 `(0, 0.0000, 100.000000)` | 清关关税滞后到账蓝补 `ΔC = +300.0000` | $Q_0 = 0 \implies \alpha = 0$，严禁出现「`0` 件挂 `¥300`」脏快照 | 快照金额保持 `0.0000`（均价参考保留 `100.000000`）；差异表记 `ZERO_STOCK_VARIANCE = +300.0000` |
| **5. 未关账期内原子「红冲 + 蓝补」重放** | `epoch=1`: `seq=1` 错录 `100 @ ¥120`；`seq=2` 售 `40` 件结转 `¥4,800`；现 `(60, 7200.0000, 120.000000)` | 同未关账期执行原子「红冲 `seq=1` + 蓝补 `100 @ ¥100`」（`RETROACTIVE_REPLAY`） | 追加 `seq=3`（`-100, -12000`）与 `seq=4`（`+100, +10000`）；重算 `epoch=2`：`v=1` 得 `100 @ 100`，`v=2` 售 `40` 件应结转 `¥4,000` | `epoch=1` 标 `superseded_by_epoch=2`；`epoch=2` 当前快照 `(60, 6000.0000, 100.000000)`；自动记 `RETROACTIVE_COGS_ADJUSTMENT = -800.0000`；写入审计前后对比 JSON |

---

### 4.4 会计期间关账与重算控制台（`cost_accounting_period`）

- **期间表 `cost_accounting_period`**：
  - `period_key VARCHAR(7) UNIQUE NOT NULL`（如 `2026-12`）、`period_start DATE NOT NULL`、`period_end DATE NOT NULL`、`status VARCHAR(16) NOT NULL`（`OPEN` / `CLOSING` / `CLOSED`）、`closed_by VARCHAR(64) NULL`、`closed_at TIMESTAMP NULL`、`snapshot_count INT NOT NULL DEFAULT 0`、`total_inventory_value_base NUMERIC(19, 4) NOT NULL DEFAULT 0`、`version BIGINT NOT NULL DEFAULT 0`。
- **关账规则**：
  1. **严格顺序关账**：若上一期仍为 `OPEN`，禁止跨越关账下一期（抛 `COST_PERIOD_PREVIOUS_OPEN (5050)`）；
  2. 关账动作扫描全仓 `inventory_cost_snapshot`，按当前 `projection_epoch` 冻结写入 `inventory_cost_period_snapshot`，统计期末总仓存货金额 `total_inventory_value_base`，并写入一条 `action_type = PERIOD_CLOSED` 的系统级审计日志；
  3. 允许仅拥有 `inventory:cost:recalculate` 权限的管理员在**未关账期**触发投影重算验证（校验 `inventory_cost_ledger` 汇总与 `inventory_cost_snapshot` 一致性），若一致则仅记录验账审计日志，若存在因历史补录产生的漂移则递增 `projection_epoch` 自愈修复。

---

## 5. 结算增强设计（`waves-settlement` + `waves-task`）

### 5.1 多币种同池结算与汇兑损益（`V3__settlement_currency_terms_and_reconciliation.sql`）

1. **多币种与本位币字段扩展**：
   - `settlement_item` 新增：`currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY'`、`exchange_rate NUMERIC(19,6) NOT NULL DEFAULT 1.000000`、`amount_base NUMERIC(19,4) NOT NULL DEFAULT 0`、`tax_amount NUMERIC(19,4) NOT NULL DEFAULT 0`、`sku_code VARCHAR(64) NULL`（便于单据溯源与导出）；
   - `settlement_order` 新增：`currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY'`、`exchange_rate NUMERIC(19,6) NOT NULL DEFAULT 1.000000`、`total_amount_base NUMERIC(19,4) NOT NULL DEFAULT 0`、`paid_amount_base NUMERIC(19,4) NOT NULL DEFAULT 0`、`fx_gain_loss_base NUMERIC(19,4) NOT NULL DEFAULT 0`、`due_date DATE NULL`、`credit_term_code VARCHAR(64) NULL`、`version BIGINT NOT NULL DEFAULT 0`（补齐结算单并发付款乐观锁）；
   - `payment` 新增：`currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY'`、`exchange_rate NUMERIC(19,6) NOT NULL DEFAULT 1.000000`、`amount_base NUMERIC(19,4) NOT NULL DEFAULT 0`、`fx_gain_loss_base NUMERIC(19,4) NOT NULL DEFAULT 0`。
2. **同结算单严格单币种吸收（禁止跨币种混加）**：
   - `CreateSettlementOrderRequest` 新增可选 `currencyCode: String = "CNY"`；
   - `SettlementOrderService.create` 按 `(direction, counterpartyType, counterpartyCode, currencyCode)` 吸收未结算明细；若前端传入跨币种明细编码强制合并，抛出 `SETTLEMENT_CURRENCY_MISMATCH (3011)`；
   - `SettlementOrderRepository` 的唯一周期冲突校验同步把 `currencyCode` 纳入判定（允许同一供应商同周期分别开立一张 `USD` 结算单与一张 `CNY` 结算单）。
3. **收付款汇兑损益自动计算（`PaymentService.create`）**：
   - `CreatePaymentRequest` 支持可选 `exchangeRate: BigDecimal?`（缺省时调用 `BaseExchangeRateFeignClient` 按 `paidAt` 所在日解析最新汇率，或取结算单记账汇率）；
   - 原币实付 `amount` 与单据记账汇率 `order.exchangeRate`、实付汇率 `payRate` 计算本位币变动：
     - `bookAmountBase = round_4(paymentAmount * order.exchangeRate)`
     - `paidAmountBase = round_4(paymentAmount * payRate)`
     - `fxGainLossBase`（正 = 汇兑收益，负 = 汇兑损失）：
       - 应付（`PAYABLE`）：`fxGainLossBase = bookAmountBase - paidAmountBase`（例如记账时 100 USD = ¥720，实付时汇率跌至 7.10 只花了 ¥710 → 汇兑收益 `+¥10`）；
       - 应收（`RECEIVABLE`）：`fxGainLossBase = paidAmountBase - bookAmountBase`（例如记账 ¥720，实收时汇率涨至 7.30 多收 ¥730 → 汇兑收益 `+¥10`）；
   - 累加刷新 `order.paidAmount`、`order.paidAmountBase` 与 `order.fxGainLossBase`。
4. **消费调账事件与多包裹头程运费**：
   - `SettlementEventConsumer` 新增 `@KafkaListener(topics = ["SettlementAdjustmentRequested"])`，继续依赖 `(source_type, source_code)` 数据库唯一约束保证重投幂等；
   - 多包裹货件完成时由 `MultiPackageShipmentService` 同步发出 `ShipmentFreightSettlementRequested`，使海外调拨物流头程运费自动进入物流商应付结算池。

### 5.2 账期管理与 AR/AP 账龄分析

1. **往来方账期配置表 `counterparty_credit_term`**：
   - `term_code VARCHAR(64) UNIQUE NOT NULL`
   - `counterparty_type VARCHAR(32) NOT NULL`、`counterparty_code VARCHAR(64) NOT NULL`（构成 `UNIQUE (counterparty_type, counterparty_code)`）
   - `term_type VARCHAR(32) NOT NULL`（`PREPAID` 预付/现结 / `NET_DAYS` 出账后 N 天 / `MONTHLY_CLOSE` 月结次月固定日）
   - `net_days INT NOT NULL DEFAULT 0`（`NET_DAYS` 天数，如 30/60/90 天）
   - `cutoff_day INT NULL`（月结截止日 `1..31`，自动按当月最大天数安全截断）
   - `payment_day INT NULL`（月结次月付款日 `1..31`）
   - `default_currency VARCHAR(16) NOT NULL DEFAULT 'CNY'`、`credit_limit_base NUMERIC(19,4) NULL`、`status INT NOT NULL DEFAULT 1`、`version BIGINT NOT NULL DEFAULT 0`。
2. **到期日纯函数 `CreditTermCalculator`**：
   - 创建结算单时依据往来方账期规则与 `periodEnd`（无规则默认按 `periodEnd` 即期到期）计算 `dueDate`：
     - `PREPAID` → `periodEnd`；
     - `NET_DAYS` → `periodEnd.plusDays(netDays)`；
     - `MONTHLY_CLOSE` → 若 `periodEnd.dayOfMonth <= cutoffDay`，取下个月第 `min(paymentDay, lengthOfMonth)` 日；否则顺延再下个月，彻底避免 2 月 30 日或 4 月 31 日越界异常。
3. **AR/AP 账龄分析接口**：
   - `GET /api/settlement-order/aging?asOfDate=...&direction=...&counterpartyType=...`：
     - 统计所有未结清（`status NOT IN ('PAID', 'CLOSED', 'CANCELLED')`）结算单的未付余额 `unpaidAmount = totalAmount - paidAmount` 与本位币未付额 `unpaidAmountBase`；
     - 按 `overdueDays = ChronoUnit.DAYS.between(dueDate, asOfDate)` 分桶汇总：`NOT_DUE`（$\le 0$）、`OVERDUE_1_30`（$1..30$）、`OVERDUE_31_60`（$31..60$）、`OVERDUE_61_90`（$61..90$）、`OVERDUE_90_PLUS`（$>90$）；
   - 同时暴露平铺行接口 `GET /api/settlement-order/aging/rows`，直接供 `waves-task` 声明式账龄报表导出拉取。

### 5.3 对账单与差异核销工作流

1. **数据模型**：
   - **`reconciliation_statement`（对账单主表）**：
     - `statement_code VARCHAR(64) UNIQUE NOT NULL`、`settlement_order_code VARCHAR(64) NOT NULL`、`direction VARCHAR(32) NOT NULL`、`counterparty_type VARCHAR(32) NOT NULL`、`counterparty_code VARCHAR(64) NOT NULL`、`counterparty_name VARCHAR(255) NOT NULL`、`currency_code VARCHAR(16) NOT NULL`、`period_start DATE NOT NULL`、`period_end DATE NOT NULL`
     - `system_amount NUMERIC(19,4) NOT NULL`（我方系统结算单总额）、`counterparty_amount NUMERIC(19,4) NULL`（对方对账总额）、`discrepancy_amount NUMERIC(19,4) NOT NULL DEFAULT 0`（`counterpartyAmount - systemAmount`）
     - `status VARCHAR(32) NOT NULL`（`DRAFT` / `SENT` / `DISPUTED` / `CONFIRMED` / `CANCELLED`）
     - `sent_at TIMESTAMP NULL`、`confirmed_at TIMESTAMP NULL`、`confirmed_by VARCHAR(64) NULL`、`remark TEXT NULL`、`version BIGINT NOT NULL DEFAULT 0`
   - **`reconciliation_discrepancy`（对账差异明细表）**：
     - `statement_id BIGINT FK`、`discrepancy_code VARCHAR(64) UNIQUE NOT NULL`、`source_code VARCHAR(64) NULL`、`discrepancy_type VARCHAR(32) NOT NULL`（`PRICE_DIFF` / `QTY_DIFF` / `MISSING_ITEM` / `EXTRA_ITEM` / `OTHER`）
     - `system_amount NUMERIC(19,4) NOT NULL`、`counterparty_amount NUMERIC(19,4) NOT NULL`、`diff_amount NUMERIC(19,4) NOT NULL`
     - `resolution VARCHAR(32) NULL`（`ADJUST_SETTLEMENT` 调增/减本期结算 / `DEFER_NEXT_PERIOD` 挂账下期 / `REJECTED` 驳回对方差异）
     - `resolution_note VARCHAR(500) NULL`、`generated_item_code VARCHAR(64) NULL`、`resolved_by VARCHAR(64) NULL`、`resolved_at TIMESTAMP NULL`。
2. **状态机与联动规则**：
   - 由 `DRAFT` 创建对账单（要求关联结算单处于 `CONFIRMED` 且尚无未作废对账单）→ `send` 置为 `SENT`；
   - 录入对方反馈金额（`recordCounterpartyFeedback`）：
     - 若总金额一致且无差异明细，自动置 `CONFIRMED`（支持手动 `confirm`）；
     - 若存在金额差异或提交了差异条目，置为 `DISPUTED`；
   - 逐条核销差异（`resolveDiscrepancy`）：
     - `ADJUST_SETTLEMENT`：在 `waves-settlement` 内同事务创建一条 `SettlementSourceType.MANUAL_ADJUSTMENT` 的 `SettlementItem` 并入当前 `SettlementOrder`，刷新结算单 `totalAmount` 与 `systemAmount`；
     - `DEFER_NEXT_PERIOD`：将该差异对应结算项从当前 `SettlementOrder` 释放回 `unbilled` 状态（仅当涉及关联未确认项时）并记录下期追踪备注；
     - `REJECTED`：维持我方原数，关闭差异争议；
   - 全部差异核销完成后执行 `confirm`：对账单进入 `CONFIRMED`，并**自动推进关联 `SettlementOrder` 状态由 `CONFIRMED -> RECONCILED`**，衔接后续收付款核销。

### 5.4 结算与成本报表导出（统一复用 `waves-task` 声明式框架）

1. **单页签异步报表导出（`waves-task` 注册 4 组 `@SheetModel` + `ExportBinding`）**：
   - `exporter.settlement.orders`：`GET /api/settlement-order`（权限 `settlement:report:export`）— 结算单台账（含币种、汇率、本位币金额、汇兑损益、账期到期日、状态）；
   - `exporter.settlement.items`：`GET /api/settlement-item`（权限 `settlement:report:export`）— 结算明细流水（含来源类型、单据编码、原币/汇率/本位币）；
   - `exporter.settlement.aging`：`GET /api/settlement-order/aging/rows`（权限 `settlement:report:export`）— 往来 AR/AP 账龄明细表；
   - `exporter.inventory.cost-ledger`：`GET /api/inventory/cost/ledgers`（权限 `inventory:cost:read`）— 存货成本移动加权凭证流水（含每笔前后库存、成本、移动均价及操作人）。
2. **多页签异步对账单导出（`waves-task` 扩展 `ExportBinding.sheets` + `MultiSheetRestExporter`）**：
   - `waves-settlement` 仅暴露 JSON 数据视图 `GET /api/reconciliation-statement/code/{code}/export-view`（不依赖 Apache POI）；
   - `waves-task` 注册 `exporter.settlement.reconciliation`（权限 `settlement:reconciliation:read` 或 `settlement:report:export`），一次拉取视图 JSON 并按 3 个 `@SheetModel` 输出包含「对账摘要」「结算明细」「差异核销」页签的 `.xlsx` 工作簿，任务完成后在任务中心统一追踪与下载。

---

## 6. 数据模型、领域事件、错误码与 API 契约汇总

### 6.1 Flyway 数据库迁移脚本汇总（4 个迁移文件）

> 全仓保持双 Profile（`in-memory` / `db`）行为完全一致：`in-memory` 同步新增对应内存仓储实现并校验唯一约束与锁语义。

1. **`db/migration/waves-base/V4__exchange_rate.sql`**（1 张新表 + 种子数据）：
   - `exchange_rate`（含 `uk_exchange_rate_pair_date` 与常用币种对 `CNY` 种子汇率）。
2. **`db/migration/waves-purchase/V3__purchase_cost_and_adjustments.sql`**（扩展 3 张旧表 + 4 张新表）：
   - 扩展 `purchase_order`、`purchase_order_item`、`receive_order_item`、`purchase_return`（增加 `currency_code` / `exchange_rate` / `tax_included` / `tax_rate` / 未税与分摊成本列）；
   - 新建 `purchase_cost_charge`、`purchase_cost_charge_allocation`、`purchase_price_adjustment`、`purchase_price_adjustment_item`。
3. **`db/migration/waves-inventory/V7__inventory_cost_cqrs_tables.sql`**（扩展 2 张旧表 + 9 张新表）：
   - `inbound_order_item` 与 `outbound_order_item` 追加可空成本快照列（`unit_cost_base NUMERIC(19,6)`、`total_cost_base NUMERIC(19,4)`、`currency_code VARCHAR(16)`、`exchange_rate NUMERIC(19,6)`）；
   - 新建 **9 张表**：
     1. `inventory_cost_ledger`（Write Side 不可变凭证流，`UNIQUE (idempotency_key)`、`UNIQUE (warehouse_code, sku_code, ledger_seq)`、`idx_cost_ledger_doc (source_doc_type, source_doc_code)`）；
     2. `inventory_cost_snapshot`（Read Side 当前实时快照，`UNIQUE (warehouse_code, sku_code)`）；
     3. `inventory_cost_price_snapshot`（Read Side 多版本价格快照时间线，`UNIQUE (warehouse_code, sku_code, projection_epoch, snapshot_version)`、`idx_price_snap_active (warehouse_code, sku_code, is_active, effective_at DESC)`）；
     4. `inventory_cost_adjustment`（红冲蓝减重估指令主表，`UNIQUE (adjustment_code)`）；
     5. `cost_variance_entry`（成本差异台账，`idx_cost_var_wh_sku (warehouse_code, sku_code, period_key)`）；
     6. `transfer_in_transit_cost`（调拨在途成本表，`UNIQUE (shipment_code, sku_code)`、`idx_transit_cost_to (to_warehouse_code, status)`）；
     7. `cost_accounting_period`（会计期间表，`UNIQUE (period_key)`）；
     8. `inventory_cost_period_snapshot`（期末冻结价格快照，`UNIQUE (period_key, warehouse_code, sku_code)`）；
     9. `inventory_cost_audit_log`（Audit Side 不可篡改审计链，`UNIQUE (audit_code)`、`idx_cost_audit_wh_sku (warehouse_code, sku_code, id ASC)`）。
4. **`db/migration/waves-settlement/V3__settlement_currency_terms_and_reconciliation.sql`**（扩展 3 张旧表 + 3 张新表）：
   - 扩展 `settlement_item`、`settlement_order`（含 `version` 乐观锁与升级 `(direction, counterparty_type, counterparty_code, period_start, period_end, currency_code)` 业务防重口径）、`payment`；
   - 新建 `counterparty_credit_term`、`reconciliation_statement`、`reconciliation_discrepancy`。

### 6.2 领域事件与 Feign 契约演进

#### 新增领域事件（3 类，统一定义在 `waves-common/.../event/`）

| 事件类名（= Topic 名） | Producer（Outbox） | Consumer | Kafka Key | Payload 核心字段 |
|---|---|---|---|---|
| `PurchaseCostAdjusted` | `waves-purchase` | `waves-inventory` | `` `$warehouseCode:$skuCode` `` | `adjustmentCode`, `purchaseOrderCode`, `receiveOrderCode`, `sourceInboundCode`, `warehouseCode`, `skuCode`, `adjustmentType`, `snapshotMode`, `originalBatchQty`, `deltaQty`, `deltaCostBase`, `reasonCode`, `reasonDetail`, `operatorId` |
| `SettlementAdjustmentRequested` | `waves-purchase` | `waves-settlement` | `sourceCode` | `itemCode`, `direction`, `counterpartyType`, `counterpartyCode`, `sourceType`, `sourceCode`, `currencyCode`, `exchangeRate`, `amount`, `amountBase`, `taxAmount`, `quantity`, `unitPrice`, `remark` |
| `InventoryCostChanged` | `waves-inventory` | 预留（`waves-stats` / 副投影扩展） | `` `$warehouseCode:$skuCode` `` | `warehouseCode`, `skuCode`, `ledgerCode`, `ledgerSeq`, `entryType`, `onHandQtyAfter`, `totalCostBaseAfter`, `movingAvgUnitCostAfter`, `projectionEpoch`, `snapshotVersion` |

#### 既有事件与 Feign 契约向后兼容扩展

- `SettlementItemPayload`（`waves-common`）：追加可选默认值字段 `currencyCode: String = "CNY"`、`exchangeRate: BigDecimal = BigDecimal.ONE`、`amountBase: BigDecimal? = null`、`taxAmount: BigDecimal = BigDecimal.ZERO`；
- `ShipmentCompletedPayload`（`waves-common`）：追加 `freight: BigDecimal? = null`、`freightCurrency: String = "CNY"`、`freightExchangeRate: BigDecimal? = null`；
- `clients/base-client`：新增 `BaseExchangeRateFeignClient`；
- `clients/inventory-client`：向后兼容扩展 `InboundOrderItemDto`、`OutboundOrderItemDto`、`ConfirmPartialRequest`（新增字段全部设默认值 `null`）。

### 6.3 共享枚举、错误码与 RBAC 权限

- **新增 / 扩展共享枚举（`waves-common/.../enum/`）**：
  - 新增：`CostAllocationMethod`（`BY_AMOUNT`、`BY_QUANTITY`、`BY_WEIGHT`）、`CostLedgerEntryType`、`CostAdjustmentType`（`RED_REVERSAL`、`BLUE_DEDUCTION`、`BLUE_SUPPLEMENT`、`MANUAL_REVALUATION`）、`CostAdjustmentMode`（`PROSPECTIVE_CURRENT`、`RETROACTIVE_REPLAY`）、`CostSnapshotAllocationStrategy`（`PROPORTIONAL_ON_HAND`、`ABSORB_ALL_WITH_FLOOR`）、`CostVarianceType`、`AccountingPeriodStatus`、`CreditTermType`、`ReconciliationStatus`、`DiscrepancyType`、`DiscrepancyResolution`；
  - 扩展 `SettlementSourceType`：追加 `PURCHASE_EXTRA_COST`、`PURCHASE_PRICE_ADJUSTMENT`、`TRANSFER_FREIGHT`、`MANUAL_ADJUSTMENT`；
  - 扩展 `InventoryTxType`：追加 `PURCHASE_RETURN_OUT`（修正 `OutboundOrderService` 原将采购退货记作 `TRANSFER_OUT` 的遗留）。
- **新增错误码（`BusinessException`，不与既有区间重叠）**：
  - 结算域 `3xxx`：`SETTLEMENT_CURRENCY_MISMATCH = 3011`、`CREDIT_TERM_NOT_FOUND = 3012`、`CREDIT_TERM_DUPLICATE = 3013`、`RECONCILIATION_NOT_FOUND = 3014`、`RECONCILIATION_CODE_DUPLICATE = 3015`、`RECONCILIATION_STATUS_INVALID = 3016`、`RECONCILIATION_UNRESOLVED_DISCREPANCY = 3017`
  - 采购域 `4xxx`：`PURCHASE_COST_CHARGE_NOT_FOUND = 4015`、`PURCHASE_COST_CHARGE_DUPLICATE = 4016`、`PURCHASE_COST_CHARGE_STATUS_INVALID = 4017`、`PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND = 4018`、`PURCHASE_PRICE_ADJUSTMENT_DUPLICATE = 4019`、`PURCHASE_PRICE_ADJUSTMENT_INVALID = 4020`
  - 库存成本域 `5xxx`：`COST_SNAPSHOT_NOT_FOUND = 5044`、`COST_LEDGER_NOT_FOUND = 5045`、`COST_ALREADY_REVERSED = 5046`、`COST_ADJUSTMENT_INVALID = 5047`、`COST_ADJUSTMENT_DUPLICATE = 5048`、`COST_PERIOD_CLOSED = 5049`、`COST_PERIOD_PREVIOUS_OPEN = 5050`、`COST_TRANSIT_RECORD_MISSING = 5051`、`COST_AUDIT_CHAIN_BROKEN = 5052`
  - 基础数据汇率 `91xx`：`EXCHANGE_RATE_NOT_FOUND = 9108`、`EXCHANGE_RATE_INVALID = 9109`
- **新增 RBAC 权限（体现财务职责分离 SoD）**：
  - `BaseDomainPermission`：`EXCHANGE_RATE_READ("base:exchange_rate:read", ...)`、`EXCHANGE_RATE_WRITE("base:exchange_rate:write", ...)`
  - `PurchasePermission`：`COST_READ("purchase:cost:read", ...)`、`COST_WRITE("purchase:cost:write", ...)`、`COST_ADJUST("purchase:cost:adjust", ...)`
  - `InventoryPermission`：`COST_READ("inventory:cost:read", ...)`、`COST_ADJUST("inventory:cost:adjust", ...)`、`COST_RECALCULATE("inventory:cost:recalculate", ...)`、`COST_AUDIT("inventory:cost:audit", ...)`
  - `SettlementPermission`：`CREDIT_TERM_READ("settlement:credit_term:read", ...)`、`CREDIT_TERM_WRITE("settlement:credit_term:write", ...)`、`RECON_READ("settlement:reconciliation:read", ...)`、`RECON_WRITE("settlement:reconciliation:write", ...)`、`RECON_CONFIRM("settlement:reconciliation:confirm", ...)`、`REPORT_EXPORT("settlement:report:export", ...)`

### 6.4 REST API 端点全集

| 服务 | 方法与路径 | 权限 | 说明 |
|---|---|---|---|
| `waves-base` | `GET /api/base/exchange-rates` / `POST` / `PUT /{id}` | `EXCHANGE_RATE_READ/WRITE` | 汇率主数据分页查询与维护 |
| `waves-base` | `GET /api/base/exchange-rates/resolve` | `EXCHANGE_RATE_READ` | 按 `from` / `to` / `asOf` 解析生效汇率 |
| `waves-purchase` | `GET/POST /api/purchase-cost/charges`、`POST /charges/{code}/post`、`/reverse` | `COST_READ/WRITE/ADJUST` | 采购附加费用归集、分摊预览、过账与红冲 |
| `waves-purchase` | `GET/POST /api/purchase-cost/adjustments`、`POST /adjustments/{code}/post` | `COST_READ/ADJUST` | 采购事后价差红冲 / 蓝减 / 蓝补调账单 |
| `waves-inventory` | `GET /api/inventory/cost/snapshots`、`GET /snapshots/{wh}/{sku}` | `COST_READ` | 存货移动加权平均实时成本查询 |
| `waves-inventory` | `GET /api/inventory/cost/price-snapshots`、`GET /price-snapshots/diff` | `COST_READ` | 价格快照版本/Epoch 历史时间线查询、任意时点反查与 Epoch Diff 对比 |
| `waves-inventory` | `GET /api/inventory/cost/ledgers`、`GET /variances`、`GET /in-transit` | `COST_READ` | 不可变成本凭证流、成本差异台账与调拨在途成本查询 |
| `waves-inventory` | `POST /api/inventory/cost/adjustments/red-reversal`、`POST /blue-adjustment`、`POST /red-reverse-and-repost`、`POST /manual-revaluation` | `COST_ADJUST` | 红冲、蓝减/蓝补、原子红冲+蓝补与人工重估（均支持 `dryRun=true` 试算影响） |
| `waves-inventory` | `POST /api/inventory/cost/projections/rebuild` | `COST_RECALCULATE` | 未关账期间 CQRS 事件重放生成新 `projectionEpoch` |
| `waves-inventory` | `GET /api/inventory/cost/periods`、`POST /periods/{periodKey}/close` | `COST_READ` / `COST_RECALCULATE` | 会计期间列表与顺序关账冻结快照 |
| `waves-inventory` | `GET /api/inventory/cost/audits`、`GET /audits/verify-chain` | `COST_AUDIT` | 不可篡改审计日志检索与 SHA-256 哈希链防篡改验签 |
| `waves-settlement` | `GET/POST/PUT /api/credit-term` | `CREDIT_TERM_READ/WRITE` | 往来方账期配置管理 |
| `waves-settlement` | `GET /api/settlement-order/aging`、`GET /aging/rows` | `ORDER_READ` / `REPORT_EXPORT` | AR/AP 账龄分桶分析与平铺导出数据源 |
| `waves-settlement` | `GET/POST /api/reconciliation-statement`、`PUT /code/{code}/send`、`/feedback`、`/discrepancies/{id}/resolve`、`/confirm`、`/cancel`、`GET /code/{code}/export` | `RECON_READ/WRITE/CONFIRM` | 对账单创建、发出、回填对方金额、差异核销、确认联动与单张导出 |

---

## 7. 工程、网关、可观测性与前端 B2 规划

### 7.1 基础设施、网关与 Outbox/DLT 接线

1. **API Gateway 新增 3 条路由（43 -> 46 条）**：
   - `waves-gateway/src/main/resources/application.yml` 与 `application-docker.yml` 新增：
     - `purchase-cost-service`：`/api/purchase-cost/**` → `:8085`
     - `credit-term-service`：`/api/credit-term/**` → `:8083`
     - `reconciliation-statement-service`：`/api/reconciliation-statement/**` → `:8083`
   - `GatewayRoutingE2ETest` 补充新路由回归用例。
2. **依赖与容器编排（`deploy/docker-compose.yml`）**：
   - `waves-purchase` 与 `waves-settlement` `pom.xml` 新增 `waves-base-client` 依赖；Compose 环境变量补充 `BASE_SERVICE_URL: http://waves-base:8084`、`WAVES_BASE_VALIDATION_ENABLED: "true"` 与 `depends_on: waves-base: service_healthy`。
3. **Outbox / DLT 运维接线**：
   - `waves-inventory/src/main/resources/application-db.properties`：`waves.eventing.dlt.archive.topics` 追加 `PurchaseCostAdjusted-dlt,TransferCompleted-dlt`；
   - `waves-settlement/src/main/resources/application-db.properties`：`waves.eventing.dlt.archive.topics` 追加 `SettlementAdjustmentRequested-dlt`；
   - `waves-frontend/src/lib/schemas/ops.ts`：`OUTBOX_OPS_SERVICES` 为 `waves-purchase` 追加 `PurchaseCostAdjusted`、`SettlementAdjustmentRequested`，为 `waves-inventory` 追加 `InventoryCostChanged`；`DLT_OPS_SERVICES` 同步补齐消费死信主题。

### 7.2 可观测性指标与 Prometheus 告警

- `waves-inventory` 注册 Micrometer 指标：
  - `waves_inventory_cost_command_total{entryType,outcome}`
  - `waves_inventory_cost_adjustment_total{adjustmentType,mode}`
  - `waves_inventory_cost_variance_amount_base_total{varianceType}`
  - `waves_inventory_cost_projection_rebuild_duration`
- `waves-settlement` 注册 Micrometer 指标：
  - `waves_settlement_fx_gain_loss_base_total{direction}`
  - `waves_settlement_reconciliation_discrepancy_total{type,resolution}`
- `deploy/observability/prometheus/rules/event-reliability.yml` 补充告警：存货成本差异异常突增、`PurchaseCostAdjusted-dlt` / `SettlementAdjustmentRequested-dlt` 死信增量、调拨在途成本超时未核销预警。

### 7.3 前端 B2 页面与轻量 Vitest 单测规划（`waves-frontend`）

1. **基础数据 — 汇率管理（`/base/exchange-rates`）**：
   - 新增人民币基准汇率维护页与生效汇率试算工具条。
2. **采购域 — 成本构成与价差调账（`/purchase/purchase-orders/$code` 增强）**：
   - 在采购单详情页补齐币种/汇率/含税未税展示、附加费用归集与分摊明细面板、以及面向已确认收货单发起价差红冲/蓝补的抽屉表单。
3. **库存域 — 存货成本与审计工作台（`/inventory/cost-ledger`）**：
   - **Tab 1 · 实时存货成本**：按仓/SKU 检索在库量、本位币总成本、移动加权平均单价与差异累计，提供**红冲 / 蓝减 / 蓝补 / 原子红冲+蓝补**试算弹窗（展示改写前 vs 改写后快照预览、留存分摊比例与预期差异）；
   - **Tab 2 · 不可变成本凭证流**：查看 `inventory_cost_ledger` 凭证流水并支持一键调用 `waves-task` 异步导出；
   - **Tab 3 · 价格快照版本与 Epoch 对比**：按单品展示时间线价格演变，支持对比调整前后 `projection_epoch` 快照 Diff；
   - **Tab 4 · 不可篡改审计与月结关账**：展示 `inventory_cost_audit_log`、`traceId` 链接与一键「SHA-256 审计链验签」，提供会计期间关账操作台。
4. **财务结算域 — 多币种、对账核销与账龄看板**：
   - `/settlements/settlement-orders` 增强：建单支持按币种筛选吸收、收付款弹窗支持填实付汇率并实时预览汇兑损益，提供对接 `/tasks` 的异步导出按钮；
   - 新增 `/settlements/reconciliations`：对账单列表与详情差异核销工作台（支持调账、挂账下期、驳回与一键下载 `.xlsx` 对账单）；
   - 新增 `/settlements/credit-terms`：往来方账期规则维护与 AR/AP 账龄五区间柱状分桶统计卡片 + 账龄明细导出。
5. **前端纯单元测试**：坚持 Node-only Vitest 轻量路线（无 DOM/Playwright），同步补齐新增/修改的 Zod `.strict()` Schema、API 封装、导航权限配置及前端红冲分摊/汇兑损益试算纯函数单测。

---

## 8. 分步实施拆单方案（6 步）与出口验收标准

### 8.1 分步拆单计划

| 步骤 | 建议 PR 范围 | 核心交付物 | 前置依赖 |
|---|---|---|---|
| **第 1 步（1/6）** | `waves-common` 契约 + `waves-base` 汇率主数据 + `clients/base-client` | `waves-common` 新增财务事件、枚举与错误码，兼容扩展 `SettlementItemPayload` / `ShipmentCompletedPayload`；`waves-base` `V4` 与双 Profile 汇率种子、接口与 `BaseExchangeRateFeignClient`；`clients/inventory-client` 兼容扩展成本/调拨参数 | 无 |
| **第 2 步（2/6）** | `waves-purchase` 采购成本构成、费用分摊与价差调账 | `V3` 迁移；PO 多币种与含税未税拆分；`PurchaseCostCharge` 分摊（`PurchaseCostAllocator`）与红冲；`PurchasePriceAdjustment` 调账与 `PurchaseCostAdjusted` / `SettlementAdjustmentRequested` Outbox；`ReceiveOrder` / `PurchaseReturn` 透传成本至库存 | 第 1 步 |
| **第 3 步（3/6）** | `waves-inventory` 移动加权平均 CQRS 核心引擎 + 调拨在途与头程运费资本化 | `V7` 迁移与双 Profile 仓储；WAC 写/读/差异模型与出入库接线（修正 `PURCHASE_RETURN_OUT`）；`waves-transfer` 交运透传 `shipmentCode` 与 `waves-logistics` 多包裹头程运费补发；`ShipmentCompleted` 资本化与 `TransferCompleted` 核对消费 | 第 1 步、第 2 步 |
| **第 4 步（4/6）** | `waves-inventory` 红冲蓝减修改价格快照、月结关账与不可篡改审计 | 当期 `PROSPECTIVE_CURRENT`（比例分摊/触底保护）与未关账 `RETROACTIVE_REPLAY`（`projectionEpoch` 重放 + 旧快照保留 Diff + 历史 COGS 差额）；`cost_accounting_period` 顺序关账；`inventory_cost_audit_log` + SHA-256 链验签；消费 `PurchaseCostAdjusted` 与 DLT 接线 | 第 3 步 |
| **第 5 步（5/6）** | `waves-settlement` 增强 + `waves-task` 报表导出 + 网关与可观测性 | `V3` 迁移；同池单币种吸收与汇兑损益；账期与 AR/AP 账龄；对账单与差异核销工作流 + 单张 `.xlsx` 下载；消费 `SettlementAdjustmentRequested`；`waves-task` 4 组导出绑定；网关 3 条新路由（43 -> 46）与 Compose/Prometheus 规则接线 | 第 1 步、第 2 步 |
| **第 6 步（6/6）** | 前端 B2 财务工作台、Vitest 单测与全链路 E2E 验收 | `/base/exchange-rates`、采购单成本面板、`/inventory/cost-ledger` 四 Tab 审计工作台、`/settlements/reconciliations`、`/settlements/credit-terms`；Vitest 单测；`waves-test` 新增 `FinanceCostAndSettlementE2ETest` 与 11 库 `db-smoke` 回归 | 第 4 步、第 5 步 |

### 8.2 出口验收标准

> **实施进度（2026-12-19）**：6 步全部代码交付完成——第 1–2 步已通过 PR #105 合入 `main`（`c7be11f`）；第 3 步（PR #106，`waves-logistics` / `waves-transfer` / `waves-inventory` WAC 核心）、第 4 步（PR #107，红冲蓝减 / 重放 / 关账 / SHA-256 审计链，基于 #106）、第 5 步（PR #108，`waves-settlement` / `waves-task` / `waves-gateway` / Compose & 告警）及第 6 步（本 PR，`waves-frontend` 财务工作台与 32 文件 / 191 条 Vitest 单测 + `waves-test` `FinanceCostAndSettlementE2ETest` & `GatewayRoutingE2ETest` 扩展）待统一合并。待合并并重建 Compose `db` 容器后，再实跑 `FinanceCostAndSettlementE2ETest` 与 11 库 `db-smoke` 勾选全部项。

- [ ] **数学守恒与防负保护不变量**：采购附加费分摊严格满足 `sum(alloc) == amountBase`；清仓出库后 `onHandQty == 0` 必有 `totalCostBase == 0.0000`；部分已出库场景下红冲/蓝减严格按在库留存比例分摊吸收，差额入 `cost_variance_entry`，绝对不产生负单价或零数量非零金额快照。
- [ ] **CQRS 价格快照修改与历史可追溯**：支持当期 `PROSPECTIVE_CURRENT`（追加 `snapshot_version`）与未关账期 `RETROACTIVE_REPLAY`（生成 `projection_epoch + 1` 并保留旧 epoch 作 Diff 对比、自动生成历史 COGS 差额）；已 `CLOSED` 期间历史单据严禁追溯重放（返回 `5049`）。
- [ ] **全链路不可篡改审计闭环**：每一笔红冲、蓝减、蓝补、人工重估、投影重放与月结关账均同事务写入 `inventory_cost_audit_log`（含 `before/after` 快照 JSON、操作人、`traceId` 与原因码），且 SHA-256 链式验签接口 `verify-chain` 100% 通过。
- [ ] **跨仓调拨在途与头程运费资本化闭环**：调拨交运成本准确移入 `transfer_in_transit_cost`，目的仓签收后连同多包裹头程运费一并按比例资本化入目的仓 WAC 均价，`TransferCompleted` 核销无无故滞留在途记录。
- [ ] **结算增强与异步导出闭环**：严格阻止跨币种合并建单，收付款准确沉淀汇兑损益 `fxGainLossBase`，账期到期日与五区间账龄统计准确，对账单差异核销调账闭环可运行，4 组异步导出与单张对账单下载均可通过网关验证。
- [ ] **全仓质量门禁全绿**：受影响后端模块单测与 JaCoCo 覆盖率门禁全部达标；前端 `pnpm typecheck && pnpm lint && pnpm test && pnpm build` 全绿；`waves-test` 11 库 `db-smoke` 与新增 `FinanceCostAndSettlementE2ETest` 在 Compose `db` 栈验证通过。
