# 前端两级菜单重构 + 运营单据子页面

## 背景

当前 waves-frontend 是 7 个一级菜单（商品/库存/采购/订单/结算/物流/调拨），每个对应单条列表 + 详情。需要：

1. 侧边栏改成可折叠的两级菜单（手风琴式）。
2. 按运营单据维度展开——例如库存下挂"库存查询 / 入库单 / 出库单 / 库存日志"。
3. 核心单据保留详情页，明细型列表只做列表。

后端 gateway 已经路由了 25+ 个 controller，但前端只暴露了 7 个一级页面。目标是按运营视角把高频业务单据直接放进导航，跳过低频主数据（SPU/SKU/属性等）。

## 决策

- **菜单交互**：手风琴折叠，每个父项点击切换。默认展开包含当前激活路由的父项。`useState` + ChevronRight 旋转实现，不引入 shadcn Sidebar/Accordion。
- **路由组织**：保留文件式路由的嵌套写法。父级 `/purchase/index.tsx` 写 `beforeLoad: () => redirect(...)` 跳到第一个子页面，避免空白页。
- **详情页范围**：核心单据（采购单/收货单/销售订单/履约订单/包裹/调拨单/入库单/出库单/结算单/运单）保留详情；明细型（库存日志、结算明细、付款记录、箱列表、物流渠道、运费模板、供应商、类目）只做列表。
- **Schema/API/Query 文件**：按既有约定，往已有 module 文件追加（如 `purchase.ts` 里追加 ReceiveOrder + Supplier），不新建碎片文件。

## 最终菜单结构

| 一级 | 二级 | 路由 | 详情 |
|---|---|---|---|
| 商品 | 商品管理 | `/goods` ✓ | ✓ (现有 $id) |
| 商品 | 类目 | `/goods/categories` ✱ | – |
| 库存 | 库存查询 | `/inventory` ✓ | – |
| 库存 | 入库单 | `/inventory/inbound-orders` ✱ | ✓ $code |
| 库存 | 出库单 | `/inventory/outbound-orders` ✱ | ✓ $code |
| 库存 | 库存日志 | `/inventory/transactions` ✱ | – |
| 采购 | 采购单 | `/purchase/purchase-orders` ← 移 | ✓ $code |
| 采购 | 收货单 | `/purchase/receive-orders` ✱ | ✓ $code |
| 采购 | 供应商 | `/purchase/suppliers` ✱ | – |
| 订单 | 销售订单 | `/orders/sales-orders` ← 移 | ✓ $code |
| 订单 | 履约订单 | `/orders/fulfillment-orders` ✱ | ✓ $code |
| 订单 | 包裹 | `/orders/packages` ✱ | ✓ $code |
| 结算 | 结算单 | `/settlements/settlement-orders` ← 移 | ✓ $code |
| 结算 | 结算明细 | `/settlements/items` ✱ | – |
| 结算 | 付款记录 | `/settlements/payments` ✱ | – |
| 物流 | 运单 | `/logistics/shipments` ← 移 | ✓ $code |
| 物流 | 物流渠道 | `/logistics/channels` ✱ | – |
| 物流 | 运费模板 | `/logistics/freight-templates` ✱ | – |
| 调拨 | 调拨单 | `/transfers/transfer-orders` ← 移 | ✓ $code |
| 调拨 | 箱列表 | `/transfers/boxes` ✱ | – |

✓ = 现有保留　✱ = 新建　← 移 = 现有路由迁移到子路径

共 20 个子页面，其中 13 个是新建。

## 关键文件改动

### 1. 侧边栏组件重写

`src/components/layout/sidebar.tsx` — 重写为分组结构：
- 数据结构：`{ label, icon, children: { label, to }[] }[]`
- 每个父项渲染为 `<button>` + ChevronRight 图标，点击切换 open 状态
- 子项用 TanStack Router 的 `<Link>` + `activeProps` 标记激活
- 用 `useLocation()` 检测当前路径，自动展开包含激活项的父项
- `lucide-react` 图标：库存 `Boxes`、采购 `ShoppingCart`、订单 `Receipt`、结算 `Wallet`、物流 `Truck`、调拨 `ArrowLeftRight`、商品 `Package`

### 2. 路由文件改动（`src/routes/_authed/`）

**保留迁移**（移到子目录，原 `index.tsx` 改 redirect）：
- `purchase/index.tsx` → redirect 到 `/purchase/purchase-orders`
- `purchase/purchase-orders/{index,$code}.tsx`（迁移自旧文件）
- `orders/index.tsx` → redirect 到 `/orders/sales-orders`
- `orders/sales-orders/{index,$code}.tsx`
- `settlements/index.tsx` → redirect 到 `/settlements/settlement-orders`
- `settlements/settlement-orders/{index,$code}.tsx`
- `logistics/index.tsx` → redirect 到 `/logistics/shipments`
- `logistics/shipments/{index,$code}.tsx`
- `transfers/index.tsx` → redirect 到 `/transfers/transfer-orders`
- `transfers/transfer-orders/{index,$code}.tsx`

**新建列表页**（每个文件遵循 goods/index.tsx 模式）：
- `goods/categories/index.tsx`
- `inventory/inbound-orders/{index,$code}.tsx`
- `inventory/outbound-orders/{index,$code}.tsx`
- `inventory/transactions/index.tsx`
- `purchase/receive-orders/{index,$code}.tsx`
- `purchase/suppliers/index.tsx`
- `orders/fulfillment-orders/{index,$code}.tsx`
- `orders/packages/{index,$code}.tsx`
- `settlements/items/index.tsx`
- `settlements/payments/index.tsx`
- `logistics/channels/index.tsx`
- `logistics/freight-templates/index.tsx`
- `transfers/boxes/index.tsx`

### 3. Schema/API/Query 扩展

往已有文件追加（避免新文件碎片化）：
- `src/lib/schemas/goods.ts` — 加 `CategorySchema`
- `src/lib/schemas/inventory.ts` — 加 `InboundOrderSchema`、`OutboundOrderSchema`、`InventoryTransactionSchema`
- `src/lib/schemas/purchase.ts` — 加 `ReceiveOrderSchema`、`SupplierSchema`
- `src/lib/schemas/order.ts` — 加 `FulfillmentOrderSchema`、`PackageSchema`
- `src/lib/schemas/settlement.ts` — 加 `SettlementItemSchema`、`PaymentSchema`
- `src/lib/schemas/logistics.ts` — 加 `LogisticsChannelSchema`、`FreightTemplateSchema`
- `src/lib/schemas/transfer.ts` — 加 `BoxSchema`（如尚无）
- `src/lib/schemas/common.ts` — 补充新枚举的中文 label map（InboundOrderStatus、OutboundOrderStatus、ReceiveOrderStatus、FulfillmentOrderStatus、PackageStatus、PaymentStatus 等；已存在的复用）

对应 `src/lib/api/{goods,inventory,purchase,order,settlement,logistics,transfer}.ts` 各加 1–3 个函数（按 `apiGet("/path", Schema)` 模式）。

对应 `src/lib/queries/use-*.ts` 各加 1–3 个 hook（按 `useQuery({ queryKey, queryFn })` 模式）。

### 4. 后端契约对齐

每个新增 schema 必须先读后端 controller + dto，确保字段对齐：
- `waves-inventory/src/main/kotlin/.../dto/{InboundOrder,OutboundOrder,InventoryTransaction}Dto.kt`
- `waves-purchase/src/main/kotlin/.../dto/{ReceiveOrder,Supplier}Dto.kt`
- `waves-order/src/main/kotlin/.../dto/{FulfillmentOrder,Package}Dto.kt`
- `waves-settlement/src/main/kotlin/.../dto/{SettlementItem,Payment}Dto.kt`
- `waves-logistics/src/main/kotlin/.../dto/{LogisticsChannel,FreightTemplate}Dto.kt`
- `waves-transfer/src/main/kotlin/.../dto/BoxDto.kt`
- `waves-goods/src/main/kotlin/.../dto/CategoryDto.kt`

BigDecimal 字段一律 `z.union([z.number(), z.string()])`；可空字段 `z.xxx().nullable()` 或 `.optional()`，按后端 DTO 决定。

## 复用的已有工具

- `src/components/data-table/data-table.tsx` — 所有列表页直接用
- `src/components/status-badge/status-badge.tsx` — 状态列直接用，传入对应 labelMap
- `src/lib/utils.ts` 的 `formatDateTime`、`formatMoney`、`formatDate`
- `src/lib/api/client.ts` 的 `apiGet`（带 ResponseDto 解包 + Zod 校验）
- 既有 list/detail 页（如 `_authed/transfers/index.tsx` + `$code.tsx`）作为模板复制结构

## 实施顺序

1. **侧边栏 + 路由壳**：先重写 sidebar.tsx，迁移现有 5 个一级路由到子目录、补 redirect。运行 dev server 验证菜单能展开/激活、所有现有页面 200。
2. **schema + api + query 扩展**：按模块批量追加。每写完一个模块跑 `pnpm typecheck` 校验。
3. **新列表页**：按库存→采购→订单→结算→物流→调拨→商品的顺序铺，每模块做完后浏览器看一眼。
4. **新详情页**：只对核心单据做，复用 `$code.tsx` 模板。

## Verification

1. `pnpm typecheck` 通过（`tsc -b --noEmit`）
2. `pnpm dev` 启动，逐项点击菜单：
   - 手风琴展开/收起正常
   - 激活路由的父项默认展开
   - 每个子页面列表加载（无后端数据的页面显示空态）
   - 详情页可点击进入、显示骨架/错误/数据三种状态
3. 浏览器 DevTools Network：每个列表请求命中 `/api/<resource>`，返回 `code: 200`
4. 现有 7 个页面迁移后无 404（旧 `/purchase` 自动跳 `/purchase/purchase-orders` 等）
