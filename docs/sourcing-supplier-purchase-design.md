# 1688 货源采集 → 供应商绑定、采购草稿池与采购单直连设计方案

> **状态**：已实现（分支 `feat/sourcing-sku-supplier-purchase`，PR #177）
>
> **上游文档**：[platform-sku-sourcing-1688-plan.md](./platform-sku-sourcing-1688-plan.md)

## 1. 背景与端到端业务闭环

### 现状痛点
1. **货源未直连采购**：1688 采集器已解析 `supplier.*`（公司名、会员 ID、旺铺链接、发货地、工厂/诚信通标识）、货源链接（`sourceUrl` / `sourceOfferId`）、最小起订量（MOQ）、运费、阶梯价与 SKU 成本价，但此前入库仅创建正式 `SPU + SKU`，供应商与采购单仍需手工录入。
2. **多单缺货易分散建单且存在误采风险**：同一供应商、同一 SKU 的多笔缺货需求如果每次直接生成正式采购单，不仅无法合并凑阶梯价，而且在销售下单环节过早自动建单或缺乏实时仓库存核查，极易在仓库有充足现货时重复采购。

### 目标闭环
在不打破模块化单体领域边界（`waves-trade/goods` ↔ `waves-supply-chain/purchase`）、不跨库直写的前提下，结合 `SkuSupplier` 货源绑定与 **非正式采购草稿池（`PurchaseDraftPool`）**，打通以下闭环：

**1688 采集建品 → 自动幂等建供应商并绑定 `SkuSupplier` → 人工 / 后续包裹分仓缺货确认后并入采购草稿池（`PDP-*`）→ 实时核查全仓可用库存与高库存（`> N`）二次确认 → 生成正式采购单（`PO-POOL-*` / `PO-AUTO-*`）**

```mermaid
flowchart LR
    A["1688 采集草稿确认入库 (waves-trade/goods)"] --> B["单事务创建 AttributeDef / SPU / SKU"]
    B --> C["EventPublisher 发布 SourcingDraftImported"]
    C --> D["SourcingDraftImportedConsumer (waves-purchase)"]
    D --> E["幂等建供应商与 SkuSupplier 绑定"]
    E --> F["人工 / 未来包裹分仓缺货确认"]
    F -->|"add-skus"| G["采购草稿池 OPEN 临时单 (PDP-*)"]
    G -->|"confirm-preview"| H["实时核查全仓可用库存 (含 0 库存仓)"]
    H -->|"可用库存 > N 需二次确认"| I["生成正式 DRAFT 采购单 (PO-POOL-*)"]
    E -->|"直接建单 from-skus"| J["生成正式 DRAFT 采购单 (PO-AUTO-*)"]
    K["SalesOrderCancelled 事件"] -.->|"自动扣减 / 归零关闭"| G
```

---

## 2. 采购草稿池（`PurchaseDraftPool`）与全仓库存防误采

> **核心定位**：`PurchaseDraftPool` 是 **非正式采购临时合单池（`OPEN`）**，用来承接同一供应商、同一币种的多笔缺货需求，**不是正式采购单**；只有人工完成全仓可用库存核查并确认后，才会转正生成正式 `DRAFT` 采购单（`PO-POOL-*`）。

### 2.1 后置入池原则（销售下单不自动入池）
- **订单域零过早耦合**：销售下单时**不自动入池**，避免「本来有现货可正常分仓分物流发走，却被误加进采购池」以及「多仓不可拆单导致的误判」。
- **触发时机后置**：
  - 当前阶段：由销售/采购人员在销售订单详情弹窗或手工调用 `POST /api/purchase-order/draft-pool/add-skus` 确认入池。
  - 后续演进：衔接包裹模块分仓分物流流程，仅当无可履约仓库（库存不足）时弹窗询问用户是否将缺口 SKU 并入采购草稿池。

### 2.2 自动合单、来源单防重与取消回滚
文件：[`PurchaseDraftPoolService.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/service/PurchaseDraftPoolService.kt)

1. **同供应商同币种自动合单**：
   - 依据 `SkuSupplierService.resolveBinding(skuCode, requestedSupplierCode)` 解析启用中的默认/指定供应商绑定；未绑定则返回 `skippedSkuCodes`。
   - 查找 `(supplierCode, currencyCode)` 下处于 `OPEN` 状态的临时单；命中则合入（`action = "MERGED"`），未命中则新建 `PDP-<yyyyMMddHHmmss>-<4位HEX>`（`action = "CREATED"`）。
   - 行项合并时累加 `demandQuantity` 与 `plannedQuantity`，刷新 `minOrderQuantity` / `sourceUrl`，并按最新 `plannedQuantity` 自动重算阶梯价。
2. **来源销售单幂等防重**：
   - 携带 `sourceOrderCode` 时，通过 `purchase_draft_pool_source` 的唯一约束 `(source_type, source_code, sku_code)` 防重，重复入池的 SKU 记入 `duplicateSkippedSkuCodes`。
   - 不携带 `sourceOrderCode` 的手工补货入池生成唯一 `MANUAL-<ts>-<4位HEX>`，允许多次追加。
3. **转正后自动开新单**：
   - 一张临时单一旦转正为 `CONVERTED`，后续同供应商的新增需求会自动开启新的 `OPEN` 临时单，不会污染已转正单据。
4. **销售单取消自动回滚**：
   - [`SalesOrderDraftPoolConsumer.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/consumer/SalesOrderDraftPoolConsumer.kt)（`groupId = "waves-purchase"`）监听 `SalesOrderCancelled`。
   - 查出包含该订单的 `OPEN` 临时单，将对应 source 置 `CANCELLED`，扣减行项需求/拟采量（下限 0），数量归零删行，剩余行重算阶梯价；整单无剩余行时自动置 `DISCARDED`（备注「来源销售订单全部取消，自动关闭」）。
   - 已转正（`CONVERTED`）的正式采购单不自动回退。

### 2.3 全仓可用库存核查与高库存二次确认
1. **环境变量配置阈值**：
   - 配置项：`waves.purchase.stock-warn-threshold=${WAVES_PURCHASE_STOCK_WARN_THRESHOLD:10}`
   - 属性类：[`PurchaseDraftPoolProperties.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/config/PurchaseDraftPoolProperties.kt)（默认值 **`10`**，同时配置于 `application.properties` 与 `application-db.properties`）。
2. **逐仓实时库存快照**：
   - `InventoryFeignClient` 新增 `listWarehouses`（`GET /api/warehouse`）与 `listBySku`（`GET /api/inventory/by-sku/{skuCode}`）。
   - `GET /api/purchase-order/draft-pool/{draftCode}/confirm-preview` 为每个 SKU 实时返回 **全部仓库（含可用库存为 0 的仓库）** 的 `availableQty` / `lockedQty` / `inTransitQty` / `totalQty` 快照，按 `availableQty DESC, warehouseCode ASC` 排序，并计算 `totalAvailableQty`、`totalInTransitQty` 与 `highStockWarning = (totalAvailableQty > stockWarnThreshold)`。
3. **后端强制二次确认拦截**：
   - `POST /api/purchase-order/draft-pool/{draftCode}/confirm` 会**实时重查**最终保留的拟采 SKU 库存。
   - 若任意待采 SKU 满足 `totalAvailableQty > stockWarnThreshold` 且未传 `confirmHighStock = true`，后端直接抛出错误码 **`4026`**（`PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED`）拒绝建单。
   - 用户在弹窗中既可**取消勾选高库存 SKU**（剔除后无需二次确认即可为其余缺货 SKU 建单），也可在知悉风险后**勾选二次确认框**携带 `confirmHighStock = true` 强制转正生成 `PO-POOL-<yyyyMMddHHmmss>-<4位HEX>`。

---

## 3. 跨域事件驱动与货源绑定（`SkuSupplier`）

### 3.1 领域边界与事件配置
- **严禁跨库直写与强耦同步 Feign**：`waves-trade/goods` 确认入库时仅写商品域表，经 `EventPublisher` 发布领域事件，不直接写入采购域（禁止直接注入 `KafkaTemplate`）。
- **事务提交语义（`SourcingImportService.publishEvent`）**：开启 Outbox（`eventPublisher.isTransactional == true`）时同事务落库；非事务 Publisher 且存在活跃事务时注册 `afterCommit()` 回调；发送失败记 `WARN` 不回滚已成功的商品入库。
- **消费者与 DLT 白名单**：
  - [`SourcingDraftImportedConsumer.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/consumer/SourcingDraftImportedConsumer.kt)：监听 `SourcingDraftImported`（`groupId = "waves-purchase"`）。
  - [`SalesOrderDraftPoolConsumer.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/consumer/SalesOrderDraftPoolConsumer.kt)：监听 `SalesOrderCancelled`（`groupId = "waves-purchase"`）。
  - [`waves-supply-chain/src/main/resources/application-db.properties`](../waves-supply-chain/src/main/resources/application-db.properties)：`allowed-consumer-groups` 追加 `waves-purchase`；`dlt.archive.topics` 追加 `SourcingDraftImported-dlt,SalesOrderCancelled-dlt`。

### 3.2 `SourcingDraftImported` 事件定义
文件：[`waves-common/src/main/kotlin/cc/miaooo/waves/common/event/SourcingDraftImported.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/event/SourcingDraftImported.kt)

所有字段均提供默认值，兼容 Jackson 反序列化与 GraalVM Native Image 反射绑定：

| 类型 | 关键字段 | 说明 |
|---|---|---|
| `SourcingDraftImported` | `aggregateId`（`draftCode`）, `payload` | Topic 名 `SourcingDraftImported` |
| `SourcingDraftImportedPayload` | `draftCode`, `sourcePlatform`（默认 `"1688"`）, `sourceOfferId`, `sourceUrl`, `spuCode`, `title`, `currency`（默认 `"CNY"`）, `minOrderQuantity`, `shippingFeeCny`, `dropshippingSupported`, `supplier`, `priceTiers`, `skus` | 采集草稿入库快照 |
| `SourcingSupplierPayload` | `companyName`, `memberId`, `shopUrl`, `shipsFrom`, `isFactory`, `isTrustPassMember` | 1688 供应商元数据 |
| `SourcingPriceTierPayload` | `minQuantity`, `maxQuantity`, `price` | 阶梯采购价档位 |
| `SourcingImportedSkuPayload` | `skuCode`, `skuName`, `sourceSkuId`, `costPriceCny`, `sourceStock` | 已入库 SKU 与成本价明细 |

### 3.3 供应商与货源绑定核心规则
- **供应商幂等建档（`SupplierService.findOrCreateFromSourcing`）**：
  - 确定性编码 `SUP-{PLATFORM}-{suffix}`（截断至 64 字符）：`suffix` 优先取过滤后的 `memberId`（`[A-Za-z0-9_-]`，≤32 位大写），缺失时取 `SHA-256(companyName)` 前 8 位大写 HEX。
  - **只补空、不覆盖**：命中已有供应商时，仅在 `sourcePlatform` / `externalMemberId` / `shopUrl` / `address` 为空时回填，绝不覆盖人工维护的名称与联系方式。
- **货源绑定唯一默认语义（`SkuSupplierService`）**：
  - 同一 `skuCode` 下最多存在一条 `isDefault = true && status = 1` 的绑定；首条启用绑定自动设为默认；停用不可为默认（抛 `4023`）；删除默认绑定后按 `isDefault DESC, status DESC, updatedAt DESC` 自动顺延至下一条启用绑定。
  - `syncFromSourcingImported` 重复消费幂等，且不会抢占用户已手动指定的其他默认供应商。
- **阶梯价与 MOQ 解析（`resolveUnitPrice`）**：
  - 按 `minQuantity` 升序校验（`minQuantity >= 1`、`maxQuantity >= minQuantity`、`price >= 0`）；筛选 `quantity >= minQuantity && (maxQuantity == null || quantity <= maxQuantity)` 中 `minQuantity` 最大的一档，未命中则回退基础 `unitPrice`。
- **直出正式采购单（`PurchaseAutoOrderService.createFromSkus`）**：
  - 供不需要进草稿池的场景直接按供应商分单：合并数量 → 解析默认/指定绑定 → 按 `supplierCode` 分组 → 生成 `PO-AUTO-<yyyyMMddHHmmss>-<4位HEX>-<序号>`（`DRAFT`）；支持 `respectMoq`（默认开启，`effectiveQty = max(totalQty, moq)` 并重算阶梯价）；全部未绑定时抛 `4021`。

### 3.4 采购域新增错误码清单
文件：[`BusinessException.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt)

| 错误码 | 常量 | 语义 |
|---|---|---|
| `4021` | `SKU_SUPPLIER_NOT_FOUND` | SKU 货源绑定不存在，或直出采购单时所选 SKU 均未绑定启用中货源 |
| `4022` | `SKU_SUPPLIER_DUPLICATE` | SKU 与供应商绑定重复（预留） |
| `4023` | `SKU_SUPPLIER_INVALID` | 绑定参数非法（SKU 为空、单价/阶梯价为负、MOQ < 1、区间倒挂、停用设为默认等） |
| `4024` | `PURCHASE_DRAFT_NOT_FOUND` | 采购草稿池临时单不存在 |
| `4025` | `PURCHASE_DRAFT_STATUS_INVALID` | 仅 `OPEN` 状态的临时单允许修改/移除/关闭/转正 |
| `4026` | `PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED` | 待采 SKU 全仓可用库存大于阈值 `N`，须传 `confirmHighStock = true` 二次确认 |
| `4027` | `PURCHASE_DRAFT_INVALID` | 草稿池入参非法（待入池/保留 SKU 为空、数量 `< 1` 或 SKU 不存在） |

---

## 4. 数据库 Schema 设计（Flyway `V4` + `V5`）

### 4.1 Flyway `V4`：供应商来源字段与 `sku_supplier`
迁移文件：[`db/migration/waves-purchase/V4__sku_supplier_and_source_fields.sql`](../db/migration/waves-purchase/V4__sku_supplier_and_source_fields.sql)

- **`supplier` 表扩展**：`source_platform VARCHAR(32) NOT NULL DEFAULT ''`、`external_member_id VARCHAR(128) NOT NULL DEFAULT ''`、`shop_url TEXT NOT NULL DEFAULT ''`。
- **`sku_supplier` 表**：

| 字段 | 类型 | 默认值 / 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | 自增主键 |
| `sku_code` / `supplier_code` | `VARCHAR(128)` | `NOT NULL` | 唯一约束 `uk_sku_supplier_sku_sup (sku_code, supplier_code)` |
| `source_platform` / `source_offer_id` / `source_sku_id` / `source_url` | `VARCHAR` / `TEXT` | 默认 `'1688'` / `''` | 1688 平台、商品与规格溯源信息 |
| `currency_code` | `VARCHAR(16)` | `NOT NULL DEFAULT 'CNY'` | 采购币种 |
| `unit_price` | `NUMERIC(19, 4)` | `NOT NULL DEFAULT 0` | 基础采购单价 |
| `price_tiers_json` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb` | 阶梯价档位 JSON 数组 |
| `min_order_quantity` | `INT` | `NOT NULL DEFAULT 1` | 最小起订量（MOQ） |
| `lead_time_days` / `shipping_fee` | `INT` / `NUMERIC(19, 4)` | 可空 | 预计交期与预估运费 |
| `is_default` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | 是否默认供应商（索引 `idx_sku_supplier_sku_default`） |
| `status` | `INTEGER` | `NOT NULL DEFAULT 1` | `1` 启用 / `0` 停用 |
| `remark` / `created_at` / `updated_at` | `TEXT` / `TIMESTAMP` | 非空默认 | 备注与审计时间 |

### 4.2 Flyway `V5`：采购草稿池（兼容 PostgreSQL 16 与 H2 PostgreSQL 模式）
迁移文件：[`db/migration/waves-purchase/V5__purchase_draft_pool.sql`](../db/migration/waves-purchase/V5__purchase_draft_pool.sql)（不使用 PG 专有部分索引）

| 表名 | 核心字段与约束 | 说明 |
|---|---|---|
| `purchase_draft_pool` | `id`, `version`（乐观锁）, `draft_code`（`UNIQUE`）, `supplier_code`, `currency_code`, `status`（`OPEN`/`CONVERTED`/`DISCARDED`）, `converted_purchase_order_code`, `converted_at`, `remark` | 临时单主表；索引 `(supplier_code, currency_code, status)` 与 `(status, updated_at)` |
| `purchase_draft_pool_item` | `id`, `draft_pool_id`（外键级联删除）, `sku_code`, `demand_quantity`, `planned_quantity`, `unit_price`, `min_order_quantity`, `source_url` | 唯一约束 `uk_pdp_item_pool_sku (draft_pool_id, sku_code)` |
| `purchase_draft_pool_source` | `id`, `draft_pool_id`（外键级联删除）, `source_type`, `source_code`, `sku_code`, `quantity`, `status`（`ACTIVE`/`CANCELLED`） | 唯一约束 `uk_pdp_source_order_sku (source_type, source_code, sku_code)`；用于幂等防重与订单取消回滚 |

---

## 5. REST API 契约与权限清单

全部接口复用网关既有路由 `/api/purchase-order/**` 与 `/api/supplier/**`，**无需修改网关配置**。

### 5.1 采购草稿池接口（`/api/purchase-order/draft-pool/**`）

| 方法 | 路径 | 权限要求 | 说明 |
|---|---|---|---|
| `GET` | `/api/purchase-order/draft-pool` | `ORDER_READ` | 分页检索临时单（支持 `status`、`supplierCode`、`keyword`） |
| `GET` | `/api/purchase-order/draft-pool/stats` | `ORDER_READ` | 返回各状态计数与当前 `stockWarnThreshold` |
| `GET` | `/api/purchase-order/draft-pool/{draftCode}` | `ORDER_READ` | 查询临时单详情（含来源订单明细） |
| `GET` | `/api/purchase-order/draft-pool/{draftCode}/confirm-preview` | `ORDER_READ` | 实时查全部仓库可用/锁定/在途库存及超阈值告警（支持 `respectMoq`） |
| `POST` | `/api/purchase-order/draft-pool/add-skus` | `ORDER_WRITE` | 将 SKU 合入 `OPEN` 临时单（传 `sourceOrderCode` 自动防重） |
| `PUT` | `/api/purchase-order/draft-pool/{draftCode}/items/{skuCode}` | `ORDER_WRITE` | 修改拟采购数量并重算阶梯价 |
| `DELETE` | `/api/purchase-order/draft-pool/{draftCode}/items/{skuCode}` | `ORDER_WRITE` | 移除行项（移除最后一行自动 `DISCARDED`） |
| `POST` | `/api/purchase-order/draft-pool/{draftCode}/confirm` | `ORDER_WRITE` | 强校验高库存阈值（未二次确认抛 `4026`）后转正生成 `PO-POOL-*` |
| `PUT` | `/api/purchase-order/draft-pool/{draftCode}/discard` | `ORDER_WRITE` | 人工关闭临时单 |

### 5.2 货源绑定与直出采购单接口

| 方法 | 路径 | 权限要求 | 说明 |
|---|---|---|---|
| `GET` | `/api/supplier/sku-bindings` | `SUPPLIER_READ` | 分页检索货源绑定（`skuCode`、`supplierCode`、`keyword`） |
| `GET` | `/api/supplier/sku-bindings/by-sku/{skuCode}` | `SUPPLIER_READ` 或 `ORDER_READ`（`ANY`） | 查询指定 SKU 下全部货源绑定 |
| `GET` | `/api/supplier/sku-bindings/by-supplier/{supplierCode}` | `SUPPLIER_READ` | 查询指定供应商关联 SKU 绑定 |
| `POST` | `/api/supplier/sku-bindings` | `SUPPLIER_WRITE` | 新增或更新货源绑定（Upsert） |
| `PUT` | `/api/supplier/sku-bindings/{id}/default` | `SUPPLIER_WRITE` | 设为默认供应商 |
| `DELETE` | `/api/supplier/sku-bindings/{id}` | `SUPPLIER_WRITE` | 解绑（删除默认自动顺延） |
| `POST` | `/api/supplier/sku-bindings/quote` | `SUPPLIER_READ` 或 `ORDER_READ`（`ANY`） | 批量解析供应商、阶梯单价、MOQ 状态及 `unboundSkuCodes` |
| `POST` | `/api/purchase-order/from-skus` | `ORDER_WRITE` | 跳过草稿池，直接按供应商分单生成 `PO-AUTO-*` |

---

## 6. 前端全链路交互（`waves-frontend`）

- **数据层**：[`src/lib/schemas/purchase.ts`](../waves-frontend/src/lib/schemas/purchase.ts)（全部 Zod `.strict()` schema，保留 `createdAt`/`updatedAt`）、[`src/lib/api/purchase.ts`](../waves-frontend/src/lib/api/purchase.ts)、[`src/lib/queries/use-purchase.ts`](../waves-frontend/src/lib/queries/use-purchase.ts)。
- **核心页面与弹窗**：
  1. **采购草稿池页面**（[`src/routes/_authed/purchase/draft-pool/index.tsx`](../waves-frontend/src/routes/_authed/purchase/draft-pool/index.tsx)，侧边栏「采购 → 采购草稿池」）：状态筛选、KPI 展示（含当前高库存阈值 `N`）、来源销售单直达链接、行内改数量重算阶梯价、删行与关闭。
  2. **核查库存并转正式采购单弹窗**（[`src/features/purchase/draft-pool-confirm-dialog.tsx`](../waves-frontend/src/features/purchase/draft-pool-confirm-dialog.tsx)）：实时展示每个 SKU 在**所有仓库**的可用与在途库存、支持取消勾选跳过高库存 SKU、超阈值高亮告警并要求勾选风险确认框后才可转正。
  3. **销售订单采购弹窗**（[`src/features/purchase/order-to-purchase-dialog.tsx`](../waves-frontend/src/features/purchase/order-to-purchase-dialog.tsx)）：主按钮为「加入采购草稿池（自动合单）」，同时保留次按钮「直接生成正式采购单」；受 `purchase:order:write` 权限门控挂载于销售订单详情页。
  4. **SKU 详情页**（[`src/routes/_authed/goods/skus/$code.tsx`](../waves-frontend/src/routes/_authed/goods/skus/$code.tsx)）与 [`sku-supplier-dialog.tsx`](../waves-frontend/src/features/purchase/sku-supplier-dialog.tsx)：管理 1688 货源绑定、阶梯价、默认切换与一键采购。
  5. **新建采购单弹窗**（[`src/features/purchase/purchase-order-dialog.tsx`](../waves-frontend/src/features/purchase/purchase-order-dialog.tsx)）：选 SKU 或改数量自动带默认供应商、阶梯价、MOQ 提示与 1688 链接。
  6. **供应商管理页**（[`src/routes/_authed/purchase/suppliers/index.tsx`](../waves-frontend/src/routes/_authed/purchase/suppliers/index.tsx)）：展示 1688 标识、旺铺外链及来源字段编辑。

---

## 7. 工程规范与避坑要点

1. **PostgreSQL + Hibernate 6 JPQL 空串哨兵规范**：[`JpaSkuSupplierRepository.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/repository/jpa/JpaSkuSupplierRepository.kt) 与 [`JpaPurchaseDraftPoolRepository.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/repository/jpa/JpaPurchaseDraftPoolRepository.kt) 所有可选字符串筛选参数均声明为非空 `String` 并以 `''` 作为哨兵（Adapter 侧 `.orEmpty()` 归一化），杜绝 `operator does not exist: text ~~ bytea`。
2. **迁移双库兼容**：`V4` 与 `V5` SQL 均兼容 PostgreSQL 16 与 H2 PostgreSQL 测试模式（不使用 PG 专有部分索引）。
3. **GraalVM Native Image 适配**：
   - [`GoodsNativeConfiguration.kt`](../waves-trade/goods/src/main/kotlin/cc/miaooo/waves/goods/config/GoodsNativeConfiguration.kt) 注册 `SourcingDraftImported` 及其 Payload。
   - [`PurchaseNativeConfiguration.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/config/PurchaseNativeConfiguration.kt) 启用 `@EnableConfigurationProperties(PurchaseDraftPoolProperties::class)`，并注册 `PurchaseDraftPoolProperties`、`SourcingDraftImported*`、`SalesOrderCancelled*`、状态枚举与全部新增 DTO；所有新增 Spring Bean 保持单一主构造函数。

---

## 8. 测试覆盖与验证记录

- **后端单测与 JaCoCo（全部 `BUILD SUCCESSFUL`）**：
  - [`PurchaseDraftPoolServiceTest.kt`](../waves-supply-chain/purchase/src/test/kotlin/cc/miaooo/waves/purchase/service/PurchaseDraftPoolServiceTest.kt)：覆盖同供应商多单合单与阶梯降价、来源单幂等防重、`SalesOrderCancelled` 扣减与归零自动关闭、`confirmPreview` 全仓（含 0 库存仓）实时展示、`4026` 高库存拦截与剔除/二次确认转正、转正后自动开新单、自定义阈值 `N` 生效。
  - `SkuSupplierAndAutoOrderTest`、`SourcingServiceAndImportTest`、`GoodsNativeConfigurationTest`、`PurchaseNativeConfigurationTest`：全部通过。
  - 最新实测覆盖率：`waves-supply-chain` **92.0%**（≥80%）、`waves-supply-chain/purchase` **90.3%**（≥78%）、`waves-trade` **92.0%**（≥80%）、`waves-trade/goods` **88.5%**（≥82%）、`waves-trade/order` **74.7%**（≥62%），合计 **87.5%**。
- **前端校验**：
  - `src/lib/schemas/purchase.test.ts` 与 `src/components/layout/nav-config.test.ts`（含「采购草稿池」导航过滤断言）全部通过。
  - `pnpm biome check`：285 文件 0 问题；`pnpm typecheck`：0 错误；`pnpm test`：**43/43 文件、237/237 用例通过**；`pnpm build`：打包成功。

---

## 9. 后续演进建议

1. **包裹模块分仓分物流与缺货引导**：在包裹模块落地按店铺绑定的仓库范围（`ShopInventoryRule`）进行分仓与匹配物流；仅在无仓库可履约（库存不足）时，提示销售/运营确认是否将缺口 SKU 并入采购草稿池（复用 `POST /api/purchase-order/draft-pool/add-skus`）。
2. **拆分包裹（多仓发运）**：支持将同一订单拆分为多个包裹（如 A 包裹走 X 仓、B 包裹走 Y 仓），解决多仓各有一部分库存的履约场景。
3. **1688 货源价格/库存定时刷新**：复用 Apify 采集通道，定期对比 `source_offer_id` 最新价格与下架状态，在 `sku_supplier` 上标记价格波动提醒。
4. **跨币种汇率参考与 landed cost**：自动分单时结合 `waves-base` 汇率与 `shipping_fee` 展示预估到岸成本，辅助多供应商比价决策。
5. **SKU 维度的 `source_url` 精细化**：当 1688 商品提供分规格 SKU 链接或独立起订量时，进一步细化单规格同步逻辑。
