# 1688 货源采集 → 供应商与采购单直连设计方案（`SkuSupplier`）

> **状态**：已实现（分支 `feat/sourcing-sku-supplier-purchase`，PR #177）
>
> **上游文档**：[platform-sku-sourcing-1688-plan.md](./platform-sku-sourcing-1688-plan.md)

## 1. 背景与业务闭环目标

### 现状痛点
在 1688 货源采集功能一期落地后，采集器已经能够解析 `supplier.*`（公司名、会员 ID、旺铺链接、发货地、工厂/诚信通标识）、货源链接（`sourceUrl` / `sourceOfferId`）、最小起订量（MOQ）、运费、阶梯价与各 SKU 成本价；但确认入库时仅生成正式 `SPU + SKU`，供应商档案、SKU 与供应商的绑定关系以及采购单单价仍需人工重复录入。

### 目标闭环
在不打破模块化单体领域边界（`waves-trade/goods` ↔ `waves-supply-chain/purchase`）、不跨库直写的前提下，新增 `SkuSupplier` 货源绑定模型与跨域异步事件链路，打通以下端到端闭环：

**1688 采集建品 → 自动幂等建供应商并绑定 `SkuSupplier` → 刊登出单 → 一键按默认供应商分单并带阶梯价/MOQ 生成采购单草稿**

```mermaid
flowchart LR
    A["1688 采集草稿确认入库 (waves-trade/goods)"] --> B["单事务创建 AttributeDef / SPU / SKU"]
    B --> C["EventPublisher 发布 SourcingDraftImported"]
    C --> D["Kafka Topic: SourcingDraftImported"]
    D --> E["SourcingDraftImportedConsumer (waves-purchase)"]
    E --> F["SupplierService.findOrCreateFromSourcing (幂等建/复用供应商)"]
    E --> G["SkuSupplierService.syncFromSourcingImported (幂等绑定 SKU 货源)"]
    G --> H["SKU 详情 / 新建采购单 / 销售订单一键转采购"]
    H --> I["PurchaseAutoOrderService.createFromSkus (按供应商分单 + MOQ/阶梯价)"]
    I --> J["生成 DRAFT 采购单 (PO-AUTO-*)"]
```

---

## 2. 跨域架构与事件驱动设计

### 领域边界原则
- **严禁跨库直写与强耦同步 Feign**：`waves-trade/goods` 仅负责采集草稿入库与正式商品创建，不直接调用 `waves-purchase` 写库，避免采购域抖动阻塞商品入库事务。
- **通过 `EventPublisher` 异步解耦**：遵循项目规范，统一注入 `EventPublisher` 发布 Kafka 领域事件，禁止直接注入 `KafkaTemplate`。
- **事务提交语义（`SourcingImportService.publishEvent`）**：
  - 当 `eventPublisher.isTransactional == true`（开启 Transactional Outbox 时）或无活跃事务同步时，直接同事务写入 Outbox；
  - 当非事务性 Publisher 且存在活跃 Spring 事务时，注册 `TransactionSynchronization.afterCommit()` 在提交后发送事件。
  - 发送失败时记录 `WARN` 日志，不回滚已成功的商品入库。

### 领域事件定义
文件：[`waves-common/src/main/kotlin/cc/miaooo/waves/common/event/SourcingDraftImported.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/event/SourcingDraftImported.kt)

所有字段均提供默认值，确保 Jackson 反序列化与 GraalVM Native Image 反射绑定兼容性：

| 类型 | 关键字段 | 说明 |
|---|---|---|
| `SourcingDraftImported` | `aggregateId`（`draftCode`）, `payload` | 继承 `DomainEvent<String, SourcingDraftImportedPayload>`，Topic 名 `SourcingDraftImported` |
| `SourcingDraftImportedPayload` | `draftCode`, `sourcePlatform`（默认 `"1688"`）, `sourceOfferId`, `sourceUrl`, `spuCode`, `title`, `currency`（默认 `"CNY"`）, `minOrderQuantity`, `shippingFeeCny`, `dropshippingSupported`, `supplier`, `priceTiers`, `skus` | 采集草稿入库快照 |
| `SourcingSupplierPayload` | `companyName`, `memberId`, `shopUrl`, `shipsFrom`, `isFactory`, `isTrustPassMember` | 1688 供应商元数据 |
| `SourcingPriceTierPayload` | `minQuantity`, `maxQuantity`, `price` | 阶梯采购价档位 |
| `SourcingImportedSkuPayload` | `skuCode`, `skuName`, `sourceSkuId`, `costPriceCny`, `sourceStock` | 已入库 SKU 与成本价明细 |

### 消费与死信归档（DLT）
- **消费者**：[`SourcingDraftImportedConsumer.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/consumer/SourcingDraftImportedConsumer.kt)
  - 监听 Topic：`SourcingDraftImported`
  - 消费组：`GROUP_ID = "waves-purchase"`
  - 调用：`skuSupplierService.syncFromSourcingImported(event.payload)`
- **DLT 归档配置**：[`waves-supply-chain/src/main/resources/application-db.properties`](../waves-supply-chain/src/main/resources/application-db.properties)
  - `waves.eventing.dlt.archive.allowed-consumer-groups` 追加 `waves-purchase`
  - `waves.eventing.dlt.archive.topics` 追加 `SourcingDraftImported-dlt`

### 采购域新增错误码
文件：[`BusinessException.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt)

| 错误码 | 常量 | 语义 |
|---|---|---|
| `4021` | `SKU_SUPPLIER_NOT_FOUND` | SKU 货源绑定不存在，或一键转采购时所选 SKU 均未绑定启用中货源 |
| `4022` | `SKU_SUPPLIER_DUPLICATE` | SKU 与供应商绑定重复（预留） |
| `4023` | `SKU_SUPPLIER_INVALID` | 绑定参数非法（SKU 为空、单价/阶梯价为负、MOQ < 1、阶梯区间倒挂、停用状态设为默认、`status` 非 `0/1`） |

---

## 3. 数据库 Schema 设计（Flyway `V4`）

迁移文件：[`db/migration/waves-purchase/V4__sku_supplier_and_source_fields.sql`](../db/migration/waves-purchase/V4__sku_supplier_and_source_fields.sql)

### 3.1 扩展 `supplier` 表
| 字段 | 类型 | 默认值 / 约束 | 说明 |
|---|---|---|---|
| `source_platform` | `VARCHAR(32)` | `NOT NULL DEFAULT ''` | 来源平台（如 `1688`） |
| `external_member_id` | `VARCHAR(128)` | `NOT NULL DEFAULT ''` | 外部平台会员 ID（如 1688 `memberId`） |
| `shop_url` | `TEXT` | `NOT NULL DEFAULT ''` | 供应商店铺/旺铺链接 |

### 3.2 新增 `sku_supplier` 表
| 字段 | 类型 | 默认值 / 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | 自增主键 |
| `sku_code` | `VARCHAR(128)` | `NOT NULL` | 内部 SKU 编码 |
| `supplier_code` | `VARCHAR(128)` | `NOT NULL` | 供应商编码 |
| `source_platform` | `VARCHAR(32)` | `NOT NULL DEFAULT '1688'` | 来源平台 |
| `source_offer_id` | `VARCHAR(64)` | `NOT NULL DEFAULT ''` | 平台商品 ID（1688 `offerId`） |
| `source_sku_id` | `VARCHAR(128)` | `NOT NULL DEFAULT ''` | 平台 SKU / 规格 ID |
| `source_url` | `TEXT` | `NOT NULL DEFAULT ''` | 货源链接 |
| `currency_code` | `VARCHAR(16)` | `NOT NULL DEFAULT 'CNY'` | 采购币种 |
| `unit_price` | `NUMERIC(19, 4)` | `NOT NULL DEFAULT 0` | 基础采购单价 |
| `price_tiers_json` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb` | 阶梯价 JSON 数组（`minQuantity` / `maxQuantity` / `price`） |
| `min_order_quantity` | `INT` | `NOT NULL DEFAULT 1` | 最小起订量（MOQ） |
| `lead_time_days` | `INT` | 可空 | 预计交期（天） |
| `shipping_fee` | `NUMERIC(19, 4)` | 可空 | 预估运费 |
| `is_default` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | 是否为该 SKU 的默认供应商 |
| `status` | `INTEGER` | `NOT NULL DEFAULT 1` | `1` 启用 / `0` 停用 |
| `remark` | `TEXT` | `NOT NULL DEFAULT ''` | 备注（事件写入默认标记采集草稿单号） |
| `created_at` | `TIMESTAMP` | `NOT NULL DEFAULT NOW()` | 创建时间 |
| `updated_at` | `TIMESTAMP` | `NOT NULL DEFAULT NOW()` | 更新时间 |

**唯一约束与索引**：
- `CONSTRAINT uk_sku_supplier_sku_sup UNIQUE (sku_code, supplier_code)`：同一 SKU 与同一供应商最多一条绑定记录（支持幂等 Upsert）。
- `INDEX idx_sku_supplier_sku_default (sku_code, is_default)`：加速按 SKU 查询默认供应商。
- `INDEX idx_sku_supplier_supplier (supplier_code)`：加速按供应商反查关联 SKU。

---

## 4. 核心领域规则与算法

### 4.1 供应商幂等自动建档（`SupplierService.findOrCreateFromSourcing`）
- **确定性编码规则**：
  `SUP-{PLATFORM}-{suffix}`（整体截断至 64 字符）
  - `PLATFORM`：去除非字母数字字符并转大写（默认 `1688`）。
  - `suffix`：优先取 `memberId`（仅保留 `[A-Za-z0-9_-]`，截断 32 位并转大写）；若 `memberId` 缺失或过滤后为空，则取 `SHA-256(companyName)` 前 8 位大写十六进制（公司名亦为空时回退 `"$platform-UNKNOWN"`）。
- **只补空、不覆盖**：命中已有供应商时，仅在 `sourcePlatform`、`externalMemberId`、`shopUrl`、`address` 为空时回填采集数据，**绝不覆盖**人工维护过的名称、联系人与电话。

### 4.2 货源绑定唯一默认语义（`SkuSupplierService`）
- **启用态唯一默认**：同一 `skuCode` 下最多存在一条 `isDefault = true && status = 1` 的记录。
- **首条启用自动默认**：在 `upsert` 中，若 `status == 1` 且无其他启用/默认兄弟记录，自动设为默认。
- **停用不可为默认**：`status == 0` 时强制 `isDefault = false`；调用 `setDefault` 指向停用记录时抛出 `4023`（`SKU_SUPPLIER_INVALID`）。
- **默认切换**：`upsert` 设默认或调用 `setDefault` 时，自动将同 `skuCode` 其余绑定置为 `isDefault = false`。
- **删除顺延**：删除默认绑定后，自动按 `isDefault DESC, status DESC, updatedAt DESC` 选取同 SKU 下一条 `status == 1` 记录提升为默认。
- **事件重复消费幂等**：`syncFromSourcingImported` 对已有绑定保留其原有 `isDefault`；对新增绑定，若该 SKU 已存在其他人工设定的默认启用供应商，则新绑定设为非默认，绝不抢占人工默认设置。

### 4.3 阶梯价与 MOQ 解析（`SkuSupplierService.resolveUnitPrice`）
1. 解析 `price_tiers_json` 并按 `minQuantity` 升序校验（`minQuantity >= 1`、`maxQuantity >= minQuantity`、`price >= 0`）。
2. 给定采购数量 `quantity`，筛选满足 `quantity >= minQuantity && (maxQuantity == null || quantity <= maxQuantity)` 的档位。
3. 命中多个区间时取 `minQuantity` 最大的一档（最优惠/最精确档位）；未命中则回退基础 `unitPrice`。
4. 批量报价接口 `quote` 同时返回 `belowMoq = (reqQty < binding.minOrderQuantity)` 供前端提醒。

### 4.4 自动按供应商分单建采购单（`PurchaseAutoOrderService.createFromSkus`）
1. 合并入参中重复的 `(skuCode, supplierCode?)` 数量（最小为 1）。
2. 逐项解析启用中的绑定（若显式指定 `supplierCode` 则精确匹配，否则取默认供应商，无默认则回退第一条启用绑定）；未匹配到则记入 `skippedSkuCodes`。
3. 按解析出的 `supplierCode` 分组；同一供应商下若出现同一 SKU（如既有指定又有默认指向同一家），继续合并数量。
4. 若全部分组为空，抛出 `4021`（`SKU_SUPPLIER_NOT_FOUND`）。
5. 为每家供应商创建一张 `DRAFT` 采购单：
   - 单号格式：`PO-AUTO-<yyyyMMddHHmmss>-<4位随机大写HEX>-<序号>`
   - 若 `respectMoq == true`（默认开启），按 `effectiveQty = max(totalQty, minOrderQuantity)` 补足数量，并基于 **`effectiveQty` 重新计算阶梯价**。
   - 币种取该组首条绑定的 `currencyCode`（空则回退 `CNY`）。
6. 返回 `orders`（已创建的采购单列表）与 `skippedSkuCodes`（未绑定被跳过的 SKU）。

---

## 5. REST API 契约与权限清单

全部接口复用网关既有路由 `/api/supplier/**` 与 `/api/purchase-order/**`，**无需新增网关路由规则**。

| 方法 | 路径 | 权限要求 | 说明 |
|---|---|---|---|
| `GET` | `/api/supplier/sku-bindings` | `SUPPLIER_READ` | 分页检索货源绑定（支持 `skuCode`、`supplierCode`、`keyword`） |
| `GET` | `/api/supplier/sku-bindings/by-sku/{skuCode}` | `SUPPLIER_READ` 或 `ORDER_READ`（`ANY`） | 查询指定 SKU 下的全部货源绑定 |
| `GET` | `/api/supplier/sku-bindings/by-supplier/{supplierCode}` | `SUPPLIER_READ` | 查询指定供应商关联的 SKU 绑定 |
| `POST` | `/api/supplier/sku-bindings` | `SUPPLIER_WRITE` | 新增或更新 SKU 货源绑定（Upsert） |
| `PUT` | `/api/supplier/sku-bindings/{id}/default` | `SUPPLIER_WRITE` | 将指定绑定设为该 SKU 默认供应商 |
| `DELETE` | `/api/supplier/sku-bindings/{id}` | `SUPPLIER_WRITE` | 解除绑定（若删除默认则自动顺延） |
| `POST` | `/api/supplier/sku-bindings/quote` | `SUPPLIER_READ` 或 `ORDER_READ`（`ANY`） | 批量解析 SKU 供应商、阶梯单价、MOQ 状态及 `unboundSkuCodes` |
| `POST` | `/api/purchase-order/from-skus` | `ORDER_WRITE` | 按默认/指定供应商自动分单生成 `DRAFT` 采购单（支持 `respectMoq`） |

---

## 6. 工程规范与避坑要点

1. **PostgreSQL + Hibernate 6 JPQL 空串哨兵规范**
   在 [`JpaSkuSupplierRepository.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/repository/jpa/JpaSkuSupplierRepository.kt) 中，所有可选字符串筛选参数均声明为非空 `String`，以 `''` 作为哨兵（`:skuCode = ''`、`:supplierCode = ''`、`:keyword = ''` + `LOWER(...) LIKE LOWER(CONCAT('%', :keyword, '%'))`），并在 Adapter 中通过 `.orEmpty()` 归一化，避免 PostgreSQL 将可空 `String?` 绑定为 `bytea` 报错 `operator does not exist: text ~~ bytea`。
2. **GraalVM Native Image `RuntimeHints` 与单一构造函数**
   - [`GoodsNativeConfiguration.kt`](../waves-trade/goods/src/main/kotlin/cc/miaooo/waves/goods/config/GoodsNativeConfiguration.kt)：注册 `SourcingDraftImported` 及其全部嵌套 Payload。
   - [`PurchaseNativeConfiguration.kt`](../waves-supply-chain/purchase/src/main/kotlin/cc/miaooo/waves/purchase/config/PurchaseNativeConfiguration.kt)：注册事件/Payload 以及 `SupplierPriceTierDto`、`UpsertSkuSupplierRequest`、`SkuSupplierResponse`、`SkuQuote*`、`CreatePurchaseOrdersFromSkus*` 等全部新增 DTO。
   - 配套单测（`GoodsNativeConfigurationTest`、`PurchaseNativeConfigurationTest`）同步覆盖 hints 注册断言。
   - 新增 Service / Controller / Adapter 均保持单一主构造函数，规避 `KotlinReflectionInternalError`。

---

## 7. 前端全链路闭环（`waves-frontend`）

- **数据层**：
  - [`src/lib/schemas/purchase.ts`](../waves-frontend/src/lib/schemas/purchase.ts)：补齐供应商来源字段与 `SkuSupplier` / `Quote` / `CreatePurchaseOrdersFromSkus` 的 Zod `.strict()` schema（保留 `createdAt`/`updatedAt`）。
  - [`src/lib/api/purchase.ts`](../waves-frontend/src/lib/api/purchase.ts)：封装全部 8 个新增接口调用（`apiDelete` 使用显式 `DeletedResponseSchema`）。
  - [`src/lib/queries/use-purchase.ts`](../waves-frontend/src/lib/queries/use-purchase.ts)：封装查询与变更 Hooks，并在成功后精准失效相关查询缓存。
- **可复用弹窗组件**：
  - [`src/features/purchase/sku-supplier-dialog.tsx`](../waves-frontend/src/features/purchase/sku-supplier-dialog.tsx)：新增/编辑货源绑定（供应商、1688 链接、币种、基础单价、MOQ、运费、交期、动态阶梯价列表、默认开关）。
  - [`src/features/purchase/order-to-purchase-dialog.tsx`](../waves-frontend/src/features/purchase/order-to-purchase-dialog.tsx)：从销售订单发起采购预览，实时按数量重算阶梯价、支持 MOQ 自动补足开关与编辑采购数量，提交后展示拆分生成的 `DRAFT` 采购单直达链接。
- **4 处核心页面集成**：
  1. **供应商管理**（[`src/routes/_authed/purchase/suppliers/index.tsx`](../waves-frontend/src/routes/_authed/purchase/suppliers/index.tsx) & `supplier-dialog.tsx`）：展示 1688 来源标识、旺铺外链及来源字段编辑。
  2. **SKU 详情页**（[`src/routes/_authed/goods/skus/$code.tsx`](../waves-frontend/src/routes/_authed/goods/skus/$code.tsx)）：展示关联货源绑定表（默认标识、1688 链接、MOQ、阶梯价），支持增删改、切换默认与一键「按默认供应商采购」。
  3. **新建采购单弹窗**（[`src/features/purchase/purchase-order-dialog.tsx`](../waves-frontend/src/features/purchase/purchase-order-dialog.tsx)）：选 SKU 或改数量时自动带出默认供应商、阶梯采购价、MOQ 补足提示及 1688 链接。
  4. **销售订单详情页**（[`src/routes/_authed/orders/sales-orders/$code.tsx`](../waves-frontend/src/routes/_authed/orders/sales-orders/$code.tsx)）：受 `purchase:order:write` 权限门控展示「一键生成采购单」按钮，打开 `order-to-purchase-dialog` 自动拆单。

---

## 8. 测试覆盖与验证记录

- **后端单测与构建**：
  - `SkuSupplierAndAutoOrderTest`（`waves-supply-chain/purchase`）：覆盖供应商编码确定性与只补空语义、默认唯一性切换与删除顺延、阶梯价命中与回退、`SourcingDraftImported` 幂等消费不覆盖人工默认、按供应商自动拆单与 `respectMoq` 补足重算价、全未绑定抛 `4021`。
  - `SourcingServiceAndImportTest`（`waves-trade/goods`）：覆盖草稿入库发布 `SourcingDraftImported` 事件断言。
  - `GoodsNativeConfigurationTest` / `PurchaseNativeConfigurationTest`：覆盖新增事件与 DTO 的 `RuntimeHints` 断言。
  - JaCoCo 覆盖率（PR #177 实测）：`waves-supply-chain` **92.0%**、`waves-supply-chain/purchase` **91.3%**、`waves-trade` **92.0%**、`waves-trade/goods` **88.5%**（合计 **89.7%**）。
- **前端校验**：
  - `src/lib/schemas/purchase.test.ts`：覆盖新增 Zod schema 解析与 `.strict()` 校验。
  - 全量 `typecheck` 0 错误、Biome `lint` 283 文件 0 问题、`vitest run` 43/43 文件 236/236 用例通过、`vite build` 构建成功。

---

## 9. 后续演进建议

1. **1688 货源价格/库存定时刷新**：复用 Apify 采集通道，定期对比 `source_offer_id` 最新价格与下架状态，在 `sku_supplier` 上标记价格波动提醒。
2. **销售单出单自动补货建议**：结合 `waves-inventory` 可用库存，对缺货 SKU 自动生成带默认供应商与阶梯价的补货采购建议单。
3. **跨币种汇率参考与 landed cost**：自动分单时结合 `waves-base` 汇率与 `shipping_fee` 展示预估到岸成本，辅助多供应商比价决策。
4. **SKU 维度的 `source_url` 精细化**：当 1688 商品提供分规格 SKU 链接或独立起订量时，进一步细化单规格同步逻辑。
