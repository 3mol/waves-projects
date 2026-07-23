# 运费模板前端 + 销售单买家信息闭环

## Context

两个并列需求：

1. **运费模板前端补齐**：后端 CRUD 已完整（`FreightTemplateController` POST/PUT/GET，`CreateFreightTemplateRequest` / `UpdateFreightTemplateRequest` DTO 已就绪，DB 表已建），前端只有只读列表页（`/logistics/freight-templates/index.tsx`）。缺新建/编辑对话框 + 对应 API 接入。

2. **销售单记录买家信息并用于运单发货**：当前销售单不记录任何收件人信息，包裹交接时操作员手填目的国/区域。真实业务是销售单创建时填写买家信息，后续履约→包裹→运单链路自动继承。现在链路上**所有表都缺收件人字段**：`sales_order` / `shipment` 都没有，`fulfillment_order` 也没有快照。

本次完成后：运费模板可在前端全流程管理；销售单创建时录入买家信息，交接时自动带入运单，不再手填。

## 已定范围（不再问）

- **买家字段集**：buyerName、buyerPhone、buyerCountry（ISO 3166 2 字母）、buyerProvince、buyerCity、buyerAddress、buyerPostalCode（7 个字段）
- **数据流**：SalesOrder → 快照到 FulfillmentOrder（创建时）→ 快照到 Shipment（交接时）。三层冗余但语义清晰（销售单修改不影响在途履约）
- **运单现有 destination_country/destination_zone**：保留，分别从 buyer.country / buyer.province 自动填充（用于运费模板匹配）
- **HandoverRequest**：去掉 destinationCountry / destinationZone（现在自动继承），保留 channelCode + logisticsAttributes
- **前端交接对话框**：简化为只选渠道（+可选物流属性），展示从销售单继承的收件人信息（只读）
- **运费模板更新接口**：用现有 `UpdateFreightTemplateRequest`（只改 weight/price 4 个字段，code/channel/zone 不可改）

## 改动清单

### Phase 1：运费模板前端补齐（~0.5 天）

**1.1 API 函数**（`waves-frontend/src/lib/api/logistics.ts`）
- 新增 `createFreightTemplate(body)` → POST `/freight-template`
- 新增 `updateFreightTemplate(code, body)` → PUT `/freight-template/code/{code}`
- 新增 `getFreightTemplate(code)` → GET `/freight-template/code/{code}`

**1.2 对话框组件**（`waves-frontend/src/features/logistics/freight-template-dialog.tsx`，新建）
- 复用 `SpuDialog` 模式（`waves-frontend/src/features/goods/spu-dialog.tsx`）
- 字段：code（编辑时锁定）、channelCode（Combobox 走 `useLogisticsChannelList`）、destinationZone、firstWeight、firstWeightPrice、additionalWeight、additionalWeightPrice
- 同时支持新建 + 编辑（`defaultValues?` + `lockCode?` props）

**1.3 列表页改造**（`waves-frontend/src/routes/_authed/logistics/freight-templates/index.tsx`）
- 加"新建"按钮在 `CardHeader` 右侧
- 表格加"操作"列：编辑按钮
- 引入 `useState` 管理 dialog 开关 + 编辑目标

### Phase 2：后端买家信息字段（~1 天）

**2.1 DB 迁移**

`db/migration/waves-order/V2__sales_order_buyer_info.sql`（新建）：
```sql
ALTER TABLE sales_order
    ADD COLUMN buyer_name        VARCHAR(128),
    ADD COLUMN buyer_phone       VARCHAR(64),
    ADD COLUMN buyer_country     CHAR(2),
    ADD COLUMN buyer_province    VARCHAR(64),
    ADD COLUMN buyer_city        VARCHAR(64),
    ADD COLUMN buyer_address     VARCHAR(512),
    ADD COLUMN buyer_postal_code VARCHAR(32);
```

`db/migration/waves-order/V3__fulfillment_order_consignee_snapshot.sql`（新建）：
```sql
ALTER TABLE fulfillment_order
    ADD COLUMN consignee_name        VARCHAR(128),
    ADD COLUMN consignee_phone       VARCHAR(64),
    ADD COLUMN consignee_country     CHAR(2),
    ADD COLUMN consignee_province    VARCHAR(64),
    ADD COLUMN consignee_city        VARCHAR(64),
    ADD COLUMN consignee_address     VARCHAR(512),
    ADD COLUMN consignee_postal_code VARCHAR(32);
```

`db/migration/waves-logistics/V2__shipment_consignee.sql`（新建）：
```sql
ALTER TABLE shipment
    ADD COLUMN consignee_name        VARCHAR(128),
    ADD COLUMN consignee_phone       VARCHAR(64),
    ADD COLUMN consignee_province    VARCHAR(64),
    ADD COLUMN consignee_city        VARCHAR(64),
    ADD COLUMN consignee_address     VARCHAR(512),
    ADD COLUMN consignee_postal_code VARCHAR(32);
```

**2.2 SalesOrder 实体 + DTO**
- `waves-order/.../entity/SalesOrder.kt`：加 7 个 `@Column` 可空字段
- `waves-order/.../dto/SalesOrderDto.kt`：
  - `CreateSalesOrderRequest`：加 7 字段（`@NotBlank` name/phone/country/address，其他可选）
  - `SalesOrderResponse`：加 7 字段

**2.3 FulfillmentOrder 实体 + DTO + Service**
- `waves-order/.../entity/FulfillmentOrder.kt`：加 7 个 consignee 字段（可空）
- `waves-order/.../dto/FulfillmentOrderDto.kt`：`FulfillmentOrderResponse` 加 7 字段
- `waves-order/.../service/FulfillmentOrderService.kt:31` `create()`：创建时从 `so` 快照拷贝 7 字段到新建的 FulfillmentOrder

**2.4 Shipment 实体 + DTO**
- `waves-logistics/.../entity/Shipment.kt`：加 6 个 consignee 字段（consignee_country 不重复，复用 destination_country）
- `waves-logistics/.../dto/ShipmentDto.kt`：
  - `CreateShipmentRequest`：加 6 consignee 字段（country 走现有 destinationCountry）
  - `ShipmentResponse`：加 6 consignee 字段

**2.5 传递链路**
- `waves-order/.../dto/PackageDto.kt`：`HandoverRequest` 删掉 `destinationCountry` / `destinationZone`（可选：保留 logisticsAttributes）
- `waves-order/.../service/PackageService.kt:122-140` `handover()`：
  - 接收 HandoverRequest（只有 channelCode + logisticsAttributes）
  - 查履约单 → 从 `f.consignee*` 填 CreateShipmentRequest 的 destinationCountry（=consigneeCountry）/destinationZone（=consigneeProvince）+ 6 consignee 字段
- `waves-order/.../service/PackageService.kt:152-181` `createShipment()`：把 fulfillment 的 consignee 字段填入 CreateShipmentRequest

### Phase 3：前端买家信息接入（~1 天）

**3.1 类型 + API**
- `waves-frontend/src/lib/schemas/order.ts`：`CreateSalesOrderRequestSchema` / `SalesOrderResponseSchema` 加 7 buyer 字段；`SalesOrderItemRequestSchema` 保持
- `waves-frontend/src/lib/api/order.ts`：加 `createSalesOrder(body)` → POST `/sales-order`

**3.2 销售单新建对话框**（`waves-frontend/src/features/orders/sales-order-create-dialog.tsx`，新建）
- 字段分组：
  - 基本信息：salesOrderCode、platformOrderNo、salesPlatform（下拉）
  - 买家信息：buyerName、buyerPhone、buyerCountry、buyerProvince、buyerCity、buyerAddress、buyerPostalCode
  - 明细行：动态行表（platformSku、quantity、unitPrice）—— 参考现有 `fulfillment-create-dialog.tsx` 的 items 表格模式
- 提交调 `createSalesOrder` → invalidate `["sales-order"]`

**3.3 销售单列表页加"新建"按钮**（`waves-frontend/src/routes/_authed/orders/sales-orders/index.tsx`）
- `CardHeader` 右侧加按钮，打开 3.2 对话框

**3.4 销售单详情显示买家信息**（`waves-frontend/src/routes/_authed/orders/sales-orders/$code.tsx`）
- 在现有 `dl` 网格里加一个"买家信息"区块（7 字段展示）

**3.5 履约单详情显示快照收件人信息**（`waves-frontend/src/routes/_authed/orders/fulfillment-orders/$code.tsx`）
- `FulfillmentOrderResponse` schema 加 7 consignee 字段
- 详情页加"收件人信息"区块

**3.6 交接对话框简化**（`waves-frontend/src/routes/_authed/orders/packages/$code.tsx`）
- 去掉 destinationCountry / destinationZone 字段（改后端契约）
- 只保留 channelCode（Combobox）+ logisticsAttributes（可选）
- 对话框内额外展示只读的收件人信息区块（需要从 `usePackage` 返回值追溯到履约单 → 或者 `PackageResponse` 也带 consignee 快照）
  - 决策：让 `PackageResponse` 也带 6 个 consignee 字段（从其 fulfillment 继承），前端无需再查履约单

## 关键文件

### 后端
- `db/migration/waves-order/V2__sales_order_buyer_info.sql`（新）
- `db/migration/waves-order/V3__fulfillment_order_consignee_snapshot.sql`（新）
- `db/migration/waves-logistics/V2__shipment_consignee.sql`（新）
- `waves-order/.../entity/SalesOrder.kt` + `FulfillmentOrder.kt`
- `waves-order/.../dto/SalesOrderDto.kt` + `FulfillmentOrderDto.kt` + `PackageDto.kt`（HandoverRequest 改）
- `waves-order/.../service/SalesOrderService.kt`（create 补字段映射）+ `FulfillmentOrderService.kt:31`（create 加快照）+ `PackageService.kt:122-181`（handover + createShipment）
- `waves-order/.../entity/Package.kt`（如要让 PackageResponse 带 consignee；否则改 3.6 方案）
- `waves-logistics/.../entity/Shipment.kt` + `dto/ShipmentDto.kt`
- `waves-logistics/.../service/ShipmentService.kt:42-106`（create 时存 consignee）

### 前端
- `waves-frontend/src/lib/api/logistics.ts`（加 createFreightTemplate / updateFreightTemplate / getFreightTemplate）
- `waves-frontend/src/features/logistics/freight-template-dialog.tsx`（新）
- `waves-frontend/src/routes/_authed/logistics/freight-templates/index.tsx`（加新建/编辑按钮）
- `waves-frontend/src/lib/schemas/order.ts`（加 buyer 字段）
- `waves-frontend/src/lib/api/order.ts`（加 createSalesOrder）
- `waves-frontend/src/features/orders/sales-order-create-dialog.tsx`（新）
- `waves-frontend/src/routes/_authed/orders/sales-orders/index.tsx`（加新建按钮）+ `$code.tsx`（显示买家信息）
- `waves-frontend/src/routes/_authed/orders/fulfillment-orders/$code.tsx`（显示收件人快照）
- `waves-frontend/src/routes/_authed/orders/packages/$code.tsx`（交接对话框简化 + 收件人只读展示）

## 验证步骤

### 后端
1. `export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/21.0.8-graal`
2. 重启 waves-order / waves-logistics（Flyway 自动跑 V2/V3）
3. `docker exec waves-postgres psql -U waves -d waves_order -c "\d sales_order"` 看到 buyer_* 列
4. 创建销售单 curl（带 buyer 字段）→ 返回 200 + buyer 字段回显
5. 走完整链路：confirm sales order → create fulfillment → pick → create package → weigh → pack → handover（只传 channelCode）→ 运单带 consignee 字段

### 前端
1. `cd waves-frontend && pnpm typecheck && pnpm biome check --write src`
2. `./scripts/docker-build.sh waves-frontend && docker compose up -d waves-frontend`
3. 运费模板：
   - `/logistics/freight-templates` → 点"新建"→ 填表 → 提交 → 列表出现
   - 点"编辑"→ 改价 → 提交 → 列表更新
4. 销售单：
   - `/orders/sales-orders` → 点"新建"→ 填买家信息 + 明细 → 提交
   - 点详情 → 看到买家信息区块
   - 确认 → 生成履约单 → 履约详情显示收件人快照
   - 创建包裹 → 称重 → 打包 → 交接对话框只有渠道字段，且显示收件人只读 → 提交 → 运单详情有 consignee

### 回归
- `./scripts/happy-path.sh` 可能需要更新（SalesOrderRequest body 加 buyer 字段；HandoverRequest body 去掉 destination 字段）
- 22/22 必须通过

## 实施顺序（每阶段一个 commit）

1. **Phase 1**：运费模板前端（独立，后端不动）
2. **Phase 2**：后端买家字段 + 迁移 + 链路（独立，前端兼容老 DTO 因为新字段都可空）
3. **Phase 3**：前端买家信息 UI（依赖 Phase 2 后端就绪）

Phase 1 和 Phase 2 可并行；Phase 3 依赖 Phase 2。
