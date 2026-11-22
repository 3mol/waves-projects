# 全站前端 B2 统一改造与缺失维护能力规划

> 状态：**已评审定稿（2026-11-22）** · 基准：`origin/main`（`7083f99`） · 目标目录：`waves-frontend/` 及对应后端列表/统计接口
>
> 本文基于 2026-11-21 对全站 46 个路由文件（41 个业务页 + 5 个域名首页重定向）及 9 个后端服务全部 Controller 端点的逐一核查编写，用于指导全站前端统一迁移至 **B2 设计体系（白底蓝图 `b2-stone-white`）** 并补齐缺失的数据维护页面与单据操作能力。

---

## 一、背景与现状盘点

### 1.1 页面风格分裂现状（5 个 B2 页 vs 36 个旧版页）

全站 `_authed` 下共有 46 个路由文件，除去 5 个只做域名跳转的首页壳文件（`purchase/index.tsx`、`orders/index.tsx`、`settlements/index.tsx`、`logistics/index.tsx`、`transfers/index.tsx`），共有 **41 个实际业务页面**：

| 域 | B2 新版页 | 旧版页（`Card + DataTable + StatusBadge`） | 说明 |
|----|----------|-------------------------------------------|------|
| **调拨** | **5** | **1**（`$code` 半旧态） | `transfer-plans`（列表/详情）、`transfer-orders`（列表）、`fulfillments`（列表/详情）已采用 `b2.tsx`；`transfer-orders/$code.tsx` 虽改了面包屑但仍混用旧 `StatusBadge` 与手写网格 |
| **商品** | 0 | **9** | 平台商品（列表/详情）、SPU（列表/详情）、SKU（列表/详情）、类目、属性定义、属性组 |
| **库存** | 0 | **7** | 库存查询、入库单（列表/详情）、出库单（列表/详情）、库存日志；**缺少仓库管理页** |
| **采购** | 0 | **5** | 采购单（列表/详情）、收货单（列表/详情）、供应商；**缺少采购退货单页面** |
| **订单** | 0 | **6** | 销售订单（列表/详情）、履约订单（列表/详情）、包裹（列表/详情） |
| **物流** | 0 | **4** | 运单（列表/详情）、物流渠道、运费模板；**缺少多包裹货件页面** |
| **结算** | 0 | **5** | 结算单（列表/详情）、结算明细、付款记录 |
| **任务** | 0 | **1** | 任务中心（`tasks/index.tsx` 仍使用 `Card` 包装） |
| **合计** | **5** | **36** | **待迁移页面共 36 个，另需新增缺失业务页面若干** |

### 1.2 后端已有但前端缺失的能力盘点

对照后端 9 个可运行服务的 Controller 端点，以下能力在后端均已就绪，但前端尚未接入：

1. **完全缺失入口页面（缺页面 + 缺菜单）**：
   - **仓库管理（`waves-inventory` `/api/warehouse`）**：已有 `POST` / `PUT /code/{warehouseCode}` / `GET /code/{warehouseCode}` / `GET`，前端仅在查询页调过列表，无法新建或编辑仓库。
   - **采购退货（`waves-purchase` `/api/purchase-return`）**：已有 `POST` / `GET` / `GET /code/{returnCode}` / `PUT .../submit` / `PUT .../confirm`。
   - **多包裹货件（`waves-logistics` `/api/multi-package-shipment`）**：已有 `POST` / `GET` / `GET /code/{shipmentCode}` / `PUT .../dispatch` / `PUT .../deliver-box`（支撑调拨履约交付闭环）。
   - **平台订单同步（`waves-order-sync` `/api/sync`）**：已有 `GET /status` / `POST /trigger/{platform}`。
   - **辅助计算/分析（可选轻量入口）**：运费试算 `POST /api/freight/calculate`、采购分析 `GET /api/purchase-analysis/{by-supplier,by-sku,summary}`。
2. **已有页面但缺写操作/流转操作**：
   - **商品域（`waves-goods`）**：
     - 平台商品 Goods：缺建品（`POST /api/goods`）、状态切换上下架/停售（`PUT /api/goods/{id}/status`）、关联 SKU（`PUT /api/goods/{id}/link-sku`）。
     - SPU：列表页编辑仍用旧 `EditDialog`（分类/属性组退化成裸文本输入），缺状态启停（`PUT /api/spu/{id}/status`）。
     - SKU：缺组合品创建（`POST /api/sku/bundle`）、改价（`PUT /api/sku/{id}/price`），详情/列表缺少与 Goods/SPU 的 `DocRef` 互跳；`sku-dialog.tsx` 已有新建弹窗但编辑仍停留在旧 `EditDialog`。
   - **库存域（`waves-inventory`）**：
     - 入库单 / 出库单：缺手工创建入口（`POST /api/inbound-order`、`POST /api/outbound-order`）；出库单部分确认（`PUT .../confirm-partial`）缺少行明细选择弹窗。
     - 库存查询：缺质检冻结（`POST /api/inventory/quality-hold`）、质检释放（`POST /api/inventory/quality-release`）、库存调整（`POST /api/inventory/adjustment`）。
   - **采购域（`waves-purchase`）**：供应商缺新建/编辑（`POST` / `PUT /code/{supplierCode}`）；采购单缺新建/编辑草稿（`POST` / `PUT /code/{purchaseOrderCode}`）；收货单缺新建收货单（`POST /api/receive-order`）。
   - **订单域（`waves-order`）**：销售订单缺手工建单（`POST /api/sales-order`）。
   - **物流域（`waves-logistics`）**：物流渠道缺新建/编辑（`POST` / `PUT /code/{channelCode}`）；运费模板缺新建/编辑（`POST` / `PUT /code/{freightTemplateCode}`）；运单详情需核验确认事件/异常/完整状态流转操作。
   - **结算域（`waves-settlement`）**：结算单缺手工新建（`POST /api/settlement-order`）及详情操作按钮（`confirm` / `reconcile` / `cancel` / `close`）；结算明细缺手工创建（`POST /api/settlement-item`）及 `unbilled` / `direction` 筛选；付款记录缺登记收付款（`POST /api/payment`）。

---

## 二、存量地雷与前置排雷清单（Phase 0 必清）

在全面推广 B2 组件与新增页面前，代码中已排查出以下确定性隐患，必须在 Phase 0 一次性排除：

1. **`B2Table` 分页范围计数公式错误**（`waves-frontend/src/features/common/b2.tsx` L125–127）：
   - 当前：`start = pagination.total - (totalPages - 1 - pagination.page) * pagination.size`。当 `total=25, size=20, page=0` 时，会误计算为 `start = 5`，显示 `第 5–20 条`。
   - 修复：修正为 `start = pagination.total === 0 ? 0 : pagination.page * pagination.size + 1`。
2. **`B2_TONES` 状态色板未覆盖全域枚举**（`waves-frontend/src/features/common/b2.tsx` L51–74）：
   - 当前仅包含调拨/任务与通用 `DRAFT` / `CONFIRMED` / `CANCELLED` 等状态，缺少 `ON_SALE` / `OFF_SALE` / `SUSPENDED`、`PROCESSING`、`SHIPPED` / `PICKING` / `PACKED` / `HANDED_OVER` / `FULFILLING`、`PARTIAL_RECEIVED` / `FULLY_RECEIVED` / `RETURNED`、`RECONCILED` / `PARTIALLY_PAID` / `PAID` / `CLOSED`、`LABEL_PRINTED` / `PICKED_UP` / `CUSTOMS_CLEARED` / `OUT_FOR_DELIVERY` / `DELIVERED` / `EXCEPTION` 等。
   - 修复：按「草稿灰 / 进行中蓝 / 待处理或运输中琥珀 / 完成绿 / 异常或取消红」5 档语义统一补全映射，避免后续页面退化成无色灰标签。
3. **`PackageStatusSchema` 漏掉 `CANCELLED` 枚举**（`waves-frontend/src/lib/schemas/common.ts` L358–363）：
   - 后端 `waves-common/.../enum/PackageStatus.kt` 已新增 `CANCELLED`（PR #33 修复），但前端 Zod enum 仅列了 `CREATED` / `PACKED` / `HANDED_OVER`。遇到已取消包裹时 `.strict()` 校验会直接报错页面崩溃。
   - 修复：补全 `CANCELLED: "已取消"` 及对应 label。
4. **`confirmPartialOutboundOrder` 请求体缺失导致必报 400**（`waves-frontend/src/lib/api/inventory.ts` & `waves-frontend/src/routes/_authed/inventory/outbound-orders/$code.tsx`）：
   - 后端 `OutboundOrderController.confirmPartial` 声明 `@Valid @RequestBody request: ConfirmPartialRequest`（`items: List<SkuQty>` 非空），但前端当前调用 `apiPut(..., undefined)` 不传 body，在界面点击「部分确认」必然 400 报错。
   - 修复：API 改为接收 `ConfirmPartialRequest` 参数，并配合明细数量填写弹窗（Phase 0 先修 API 类型签名，Phase 1 落弹窗；若在 Phase 1 前阻断可临时在 Phase 0 补齐或接通）。
5. **入库单 / 出库单详情页 Query 失效 Key 不匹配**（`waves-frontend/src/lib/queries/use-inventory.ts` 与详情页）：
   - `useInboundOrder` / `useOutboundOrder` 使用复数 key（`["inbound-orders", ...]` / `["outbound-orders", ...]`），但详情页 `invalidateQueries` 写成了单数 `["inbound-order"]` / `["outbound-order"]`，导致点击确认/作废后页面不会自动刷新。
   - 修复：统一按复数或按域约定对齐。
6. **`transfers/transfer-orders/$code.tsx` 混合风格与列表未接线导出按钮**：
   - `$code.tsx` 仍使用旧 `StatusBadge` 与手写网格（`b2.tsx` 改造漏网），需换为 `B2Badge`、`InfoCard`、`SectionTitle`、`B2Table` 与 `ActionButton`；
   - `transfers/transfer-orders/index.tsx` L67 的「导出」按钮目前无 `onClick` 动作，Phase 0 对齐处理（接入已有通用导出任务弹窗或暂时移除空按钮避免死按钮）。

---

## 三、统一设计规范与契约模板

### 3.1 视觉与交互基准

全部新旧页面统一以 `waves-frontend/src/features/common/b2.tsx` 与 `waves-frontend/src/index.css` 中定义的 `b2-*` token 为唯一规范：
- **配色与容器**：白底蓝图（`paper #f7f8fa`、`line #e4e6ea`、`accent #2456d6`）、`rounded-xl` 面板圆角、无全局冗余 `Card` 外框嵌套。
- **单据互导航**：所有单据编码引用统一使用 `DocRef`（`src/features/common/doc-ref.tsx`），通过 `DOC_ROUTES` 注册表跳转对应详情页，不手写裸 `<Link>` 或纯文本编码。
- **详情页统一返回头**：位于页面最上方 `← 返回列表 / <域> / <单据编码>` 面包屑，紧接 mono 编码大标题 + `B2Badge` 状态胶囊 + 右对齐操作按钮栏；移除页面底部的旧 `Button asChild` 返回按钮。
- **表单交互升级**：新建/编辑弹窗中的编码关联字段（仓库、分类、属性组、供应商、物流渠道、SPU、SKU 等）统一采用 Combobox / Select 下拉选择，淘汰旧 `EditDialog` 的逗号分隔裸字符串输入（`goods/spus/$code.tsx` 等）。

### 3.2 两类页面分级模式（已确认）

| 模式 | 适用范围 | 页面骨架 | 后端接口要求 |
|------|----------|----------|--------------|
| **模式 A：单据域全套 B2** | 入库单、出库单、采购单、收货单、采购退货单、销售订单、履约订单、包裹、运单、多包裹货件、结算单（以及已落地的调拨计划/调拨单/调拨履约） | **列表页**：`B2PageHeader`（左标题 + 右操作）→ 4 列 `KpiCard` → 服务端状态 `FilterChips` → `B2Table`。<br>**详情页**：`B2Breadcrumb` → `B2DetailHeader` → `InfoCard` 网格 → `SectionTitle` + `B2Table` 明细/流水/关联单据表。 | 1. 新增 `GET /api/{resource}/stats` 返回 `{ total, byStatus, extra }`；<br>2. `GET /api/{resource}` 支持 `?status=A&status=B` 可重复状态过滤（InMemory + JPA 双实现 `findByStatusIn` + `countByStatus`）。 |
| **模式 B：基础资料与查询页轻量 B2** | 平台商品 Goods、SPU、SKU、类目、属性定义、属性组、仓库管理、库存查询、库存流水、供应商、物流渠道、运费模板、结算明细、付款记录、任务中心、平台同步 | **列表页**：`B2PageHeader`（左标题 + 右侧新建/导入导出等操作）→ 轻量筛选条（按需提供搜索/类型/启停态/方向切换，**不硬凑无意义 KPI 四卡**）→ `B2Table` → 创建/编辑弹窗。<br>**详情页**（若有）：`B2Breadcrumb` → `B2DetailHeader` → `InfoCard` + `B2Table` / 属性网格。 | 默认复用现有分页与查询接口；仅对已有查询参数但前端未传的端点（如 `settlement-item` 的 `unbilled`/`direction`、仓储列表等）在前端补传参数；若某基础资料页需要关键字/状态筛选再按需轻量补后端参数。 |

### 3.3 公共组件与后端契约复用设计

1. **后端公共 Stats DTO（待第 7 节确认）**：
   - 在 `waves-common/src/main/kotlin/cc/miaooo/waves/common/dto/` 抽取通用 `StatusStatsResponse(val total: Long, val byStatus: Map<String, Long>, val extra: Map<String, Long> = emptyMap())`，替代各模块重复复制粘贴（`waves-transfer` 现有 `TransferOrderStatsResponse` 可兼容保留或别名继承）。
   - 注意各服务 Controller 声明 `@GetMapping("/stats")` 必须在 `@GetMapping("/code/{code}")` 或 `/{id}` 之前（虽 `/code/...` 路径不冲突，但放字面量路由之前是好习惯）。
2. **前端 B2 组件增强（`waves-frontend/src/features/common/b2.tsx`）**：
   - 增补 `B2Breadcrumb`（统一 `← 返回列表 / 域名称 / 编码`）；
   - 增补 `B2DetailHeader`（mono 标题 + `B2Badge` + 副信息 + 右侧操作插槽）；
   - 增补 `B2SkeletonDetail` / `B2ErrorPanel`（统一详情页加载骨架与错误卡，消除每页复制 25 行 `<Card><Skeleton /></Card>`）；
   - 扩展 `doc-ref.tsx` 的 `DOC_ROUTES`（补充 `goods`、`purchase-return`、`multi-package-shipment`）与 `CODE_FIELD_TYPES`（补充 `salesOrderCode`、`fulfillmentOrderCode`、`packageCode`、`purchaseOrderCode`、`receiveOrderCode`、`returnCode`、`settlementOrderCode`、`spuCode`、`skuCode` 等）。

---

## 四、全站页面与菜单 / 接口总览矩阵

### 4.1 业务页面盘点矩阵

#### A. 商品域（`waves-goods`，模式 B 轻量 B2）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 平台商品列表 `/goods` | B | OLD | 换装 `B2PageHeader` + `B2Table`；新增「创建商品」弹窗（`POST /api/goods`）；列中关联 SKU 改 `DocRef` | 现有接口已满足（可按需补 `status` 筛选） |
| 平台商品详情 `/goods/$id` | B | OLD | `B2Breadcrumb` + `B2DetailHeader` + `InfoCard` + 属性区；新增「上下架/停售」状态切换（`PUT /{id}/status`）与「关联/换绑 SKU」弹窗（`PUT /{id}/link-sku`） | 无 |
| SPU 列表 `/goods/spus` | B | OLD | 换装 `B2PageHeader` + `B2Table`；列表/弹窗改用统一 `SpuDialog`（支持创建 & 编辑，替代裸文本 `EditDialog`）；行内或详情支持启停切换（`PUT /api/spu/{id}/status`） | 无（已有 `GET /api/spu/options` 可用于搜索选择器） |
| SPU 详情 `/goods/spus/$code` | B | OLD | `B2Breadcrumb` + `B2DetailHeader` + `InfoCard`；复用 `SpuDialog` 编辑绑定属性组/额外属性；启停按钮；底部增加「关联 SKU 列表」（调 `GET /api/sku/by-spu/{spuCode}`）并用 `DocRef` 跳转 | 无 |
| SKU 列表 `/goods/skus` | B | OLD | 换装 `B2PageHeader` + `B2Table`；保留 `ImportDialog`/`ExportDialog`；`SkuDialog` 支持单品创建与编辑 + **新增「创建组合 SKU」弹窗（`POST /api/sku/bundle`）**；`spuCode` 列改 `DocRef` | 无 |
| SKU 详情 `/goods/skus/$code` | B | OLD | `B2Breadcrumb` + `B2DetailHeader` + `InfoCard`；补充「调价」按钮（`PUT /api/sku/{id}/price`）、编辑属性弹窗、组合 SKU 子件清单表（`DocRef` 跳转子件 SKU） | 无 |
| 类目 `/goods/categories` | B | OLD | `B2PageHeader` + `B2Table`；保留新建/编辑，父级类目改为类目 Combobox 选择器 | 无 |
| 属性定义 `/goods/attribute-defs` | B | OLD | `B2PageHeader` + `B2Table`；保留新建/编辑；枚举值配置体验优化 | 无 |
| 属性组 `/goods/attribute-groups` | B | OLD | `B2PageHeader` + `B2Table`；保留新建/编辑（复用 `AttributeGroupDialog`） | 无 |

#### B. 库存域（`waves-inventory`，单据模式 A + 基础/查询模式 B）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| **仓库管理 `/inventory/warehouses`** | **B** | **缺失** | **全新页面**：`B2PageHeader` + 仓库类型 `FilterChips` + `B2Table` + 新建/编辑仓库弹窗（`POST /api/warehouse`、`PUT /code/{warehouseCode}`） | 无（Controller 4 个端点已完备） |
| 库存查询 `/inventory` | B | OLD | 换装 `B2PageHeader` + `B2Table`；仓库/SKU `DocRef`；**新增操作**：质检冻结（`POST /quality-hold`）、质检释放（`POST /quality-release`）、库存调整（`POST /adjustment`）；去掉旧字典脚注，改清晰标签 | 可按需补按仓库/SKU 筛选参数 |
| 入库单列表 `/inventory/inbound-orders` | A | OLD | 4 列 `KpiCard`（总单/进行中/已确认/手工建单）+ 状态 `FilterChips` + `B2Table` + **「手工建入库单」弹窗（`POST /api/inbound-order`）** | `GET /api/inbound-order/stats` + `GET /api/inbound-order?status=` |
| 入库单详情 `/inventory/inbound-orders/$code` | A | OLD | B2 详情页头 + `InfoCard` + `B2Table` 明细；修复 `invalidateQueries` key；来源单号用 `DocRef` | 无 |
| 出库单列表 `/inventory/outbound-orders` | A | OLD | 4 列 `KpiCard`（总单/进行中/已确认/已取消）+ 状态 `FilterChips` + `B2Table` + **「手工建出库单」弹窗（`POST /api/outbound-order`）** | `GET /api/outbound-order/stats` + `GET /api/outbound-order?status=` |
| 出库单详情 `/inventory/outbound-orders/$code` | A | OLD | B2 详情页头 + `InfoCard` + `B2Table` 明细（含待确认余量列）；**修复「部分确认」弹窗**：勾选/填写各 SKU 本次确认数量并传 `ConfirmPartialRequest`；修复 `invalidateQueries` key；来源单号 `DocRef` | 无 |
| 库存日志 `/inventory/transactions` | B | OLD | 换装 `B2PageHeader` + `B2Table`；数量变动正负色值对齐；来源单号尝试通过类型映射转 `DocRef` | 无 |

#### C. 采购域（`waves-purchase`，单据模式 A + 供应商模式 B）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 采购单列表 `/purchase/purchase-orders` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips`（全部/草稿/待确认/已发运收货中/已完成取消）+ `B2Table` + **「新建采购单」弹窗（`POST /api/purchase-order`）** | `GET /api/purchase-order/stats` + `?status=` |
| 采购单详情 `/purchase/purchase-orders/$code` | A | OLD | B2 详情 + **草稿状态支持「编辑采购单」（`PUT /code/{code}`）** + 提交/确认/发运/取消 + **快捷「创建收货单」** + 明细 `DocRef` | 无 |
| 收货单列表 `/purchase/receive-orders` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + **「新建收货单」弹窗（`POST /api/receive-order`）** | `GET /api/receive-order/stats` + `?status=` |
| 收货单详情 `/purchase/receive-orders/$code` | A | OLD | B2 详情 + `DocRef`（采购单/入库单）+ 确认收货 + **关联退货快捷跳转** | 无 |
| **采购退货列表 `/purchase/returns`** | **A** | **缺失** | **全新页面**：4 列 `KpiCard` + 状态 `FilterChips`（全部/草稿/已提交/已退货）+ `B2Table` + **「新建退货单」弹窗（`POST /api/purchase-return`）** | `GET /api/purchase-return/stats` + `?status=` |
| **采购退货详情 `/purchase/returns/$code`** | **A** | **缺失** | **全新页面**：B2 详情 + 提交（`PUT .../submit`）/ 确认退货（`PUT .../confirm`）+ 关联采购单/收货单/出库单 `DocRef` | 无 |
| 供应商 `/purchase/suppliers` | B | OLD | `B2PageHeader` + `B2Table` + **新建/编辑供应商弹窗（`POST` / `PUT /code/{supplierCode}`）**（若确定纳入采购分析，也可在此或采购概览展示按供应商统计） | 无 |

#### D. 订单域（`waves-order`，全部单据模式 A）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 销售订单列表 `/orders/sales-orders` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + **「手工建销售订单」弹窗（`POST /api/sales-order`）** | `GET /api/sales-order/stats` + `?status=` |
| 销售订单详情 `/orders/sales-orders/$code` | A | OLD | B2 详情 + 买家/金额/地址 `InfoCard` + 确认/取消/创建履约单 + 履约列表 `DocRef` | 无 |
| 履约订单列表 `/orders/fulfillment-orders` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + `DocRef` | `GET /api/fulfillment-order/stats` + `?status=` |
| 履约订单详情 `/orders/fulfillment-orders/$code` | A | OLD | B2 详情 + 拣货/取消/创建包裹 + 出库单 & 包裹 `DocRef` | 无 |
| 包裹列表 `/orders/packages` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips`（补齐 `CANCELLED`）+ `B2Table` + `DocRef` | `GET /api/package/stats` + `?status=` |
| 包裹详情 `/orders/packages/$code` | A | OLD | B2 详情 + 称重/打包/交接物流 + 履约单 & 运单 `DocRef` | 无 |

#### E. 物流域（`waves-logistics`，单据模式 A + 渠道/模板模式 B）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 运单列表 `/logistics/shipments` | A | OLD | 4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + `DocRef`（包裹/渠道） | `GET /api/shipment/stats` + `?status=` |
| 运单详情 `/logistics/shipments/$code` | A | OLD | B2 详情 + 打印面单/揽收/完成/上报轨迹事件/标记异常 + 轨迹流水 `B2Table` | 无 |
| **多包裹货件列表 `/logistics/multi-package-shipments`** | **A** | **缺失** | **全新页面**：4 列 `KpiCard` + 状态 `FilterChips` + `B2Table`（对接 `/api/multi-package-shipment`） | `GET /api/multi-package-shipment/stats` + `?status=` |
| **多包裹货件详情 `/logistics/multi-package-shipments/$code`** | **A** | **缺失** | **全新页面**：B2 详情 + 货件箱清单表 + **发运（`PUT .../dispatch`）** + **按箱签收（`PUT .../deliver-box`）** + 关联调拨履约单 `DocRef` | 无 |
| 物流渠道 `/logistics/channels` | B | OLD | `B2PageHeader` + `B2Table` + **新建/编辑物流渠道弹窗（`POST` / `PUT /code/{channelCode}`）** | 无 |
| 运费模板 `/logistics/freight-templates` | B | OLD | `B2PageHeader` + `B2Table` + **新建/编辑运费模板弹窗（`POST` / `PUT /code/{freightTemplateCode}`，含分区编辑）** +（可选）运费试算弹窗 `POST /api/freight/calculate` | 无 |

#### F. 结算域（`waves-settlement`，结算单模式 A + 明细/付款模式 B）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 结算单列表 `/settlements/settlement-orders` | A | OLD | 4 列 `KpiCard`（总单/待处理/已对账未清/已结清）+ 状态 `FilterChips` + 方向筛选 + `B2Table` + **「新建结算单」弹窗（`POST /api/settlement-order`）** | `GET /api/settlement-order/stats`；将现有 `?status=` 单值扩展为多值 `List<SettlementOrderStatus>?` |
| 结算单详情 `/settlements/settlement-orders/$code` | A | OLD | B2 详情 + 补齐全部操作按钮：**确认（`confirm`）/ 对账（`reconcile`）/ 取消（`cancel`）/ 关闭（`close`）** + 明细与付款列表 + **快捷登记收付款弹窗** | 无 |
| 结算明细 `/settlements/items` | B | OLD | `B2PageHeader` + 未出账(`unbilled`)/收付方向(`direction`)筛选（后端已支持）+ `B2Table` + **「手工创建明细」弹窗（`POST /api/settlement-item`）** + `DocRef` | 无 |
| 付款记录 `/settlements/payments` | B | OLD | `B2PageHeader` + `B2Table` + **「登记收付款」弹窗（`POST /api/payment`）** + 关联结算单 `DocRef` | 无 |

#### G. 调拨域（`waves-transfer`）与 任务 / 同步域（`waves-task` / `waves-order-sync`）

| 页面 / 路由 | 模式 | 现状 | 前端改造与补齐功能 | 后端需补接口 |
|---|---|---|---|---|
| 调拨计划列表/详情 `/transfers/transfer-plans/...` | A | **B2** | 保持，仅修复依赖的 `b2.tsx` 分页计数 bug | 无 |
| 调拨单列表 `/transfers/transfer-orders` | A | **B2** | 处理顶栏未接线的「导出」按钮（接入或隐去） | 无 |
| 调拨单详情 `/transfers/transfer-orders/$code` | A | **半旧** | 迁移到 `B2Breadcrumb` + `B2Badge` + `InfoCard` + `SectionTitle` + `B2Table` + `ActionButton` | 无 |
| 调拨履约列表/详情 `/transfers/fulfillments/...` | A | **B2** | 保持 | 无 |
| 任务中心 `/tasks` | B | OLD | 换装 `B2PageHeader` + 分类 `FilterChips`（全部/导入/导出/后台）+ `B2Table`；保留两步式导入、预览/编辑重导、进度坞与下载能力 | 无 |
| **平台订单同步 `/orders/sync`** | **B** | **缺失** | **全新页面**：`B2PageHeader` + 各平台同步状态卡片（`GET /api/sync/status`）+ 一键「触发拉单」（`POST /api/sync/trigger/{platform}`） | 无 |

---

### 4.2 左侧导航菜单调整规划（`waves-frontend/src/components/layout/sidebar.tsx`）

仅在现有 8 个一级分组下按业务归属增补 4 个缺失菜单入口（标 ★ 为新增）：

- **商品**：商品管理（`/goods`）、SPU（`/goods/spus`）、SKU（`/goods/skus`）、类目（`/goods/categories`）、属性定义（`/goods/attribute-defs`）、属性组（`/goods/attribute-groups`）
- **库存**：库存查询（`/inventory`）、★ **仓库管理（`/inventory/warehouses`）**、入库单（`/inventory/inbound-orders`）、出库单（`/inventory/outbound-orders`）、库存日志（`/inventory/transactions`）
- **采购**：采购单（`/purchase/purchase-orders`）、收货单（`/purchase/receive-orders`）、★ **采购退货（`/purchase/returns`）**、供应商（`/purchase/suppliers`）
- **订单**：销售订单（`/orders/sales-orders`）、履约订单（`/orders/fulfillment-orders`）、包裹（`/orders/packages`）、★ **平台同步（`/orders/sync`）**
- **结算**：结算单（`/settlements/settlement-orders`）、结算明细（`/settlements/items`）、付款记录（`/settlements/payments`）
- **物流**：运单（`/logistics/shipments`）、★ **多包裹货件（`/logistics/multi-package-shipments`）**、物流渠道（`/logistics/channels`）、运费模板（`/logistics/freight-templates`）
- **调拨**：调拨计划（`/transfers/transfer-plans`）、调拨单（`/transfers/transfer-orders`）、调拨履约（`/transfers/fulfillments`）
- **任务**：任务中心（`/tasks`）

---

## 五、四期实施路线与详细任务拆解

### Phase 0：B2 公共底座加固与调拨收尾（预计 0.5–1 天）

**目标**：消除 B2 组件层既有缺陷，补全跨页面通用组件与色板，清理调拨域唯一残留旧页。

- **后端**：
  - 在 `waves-common` 评估/新增通用 `StatusStatsResponse(total, byStatus, extra)`（具体形式见第 7 节评审确认）。
- **前端**：
  1. `waves-frontend/src/features/common/b2.tsx`：
     - 修复 `B2Table` 底部 `start` 计数公式；
     - 补全 `B2_TONES` 全域状态色板；
     - 抽取 `B2Breadcrumb`、`B2DetailHeader`、`B2DetailSkeleton`、`B2ErrorCard`。
  2. `waves-frontend/src/features/common/doc-ref.tsx`：
     - `DOC_ROUTES` 新增 `goods`、预留 `purchase-return`、`multi-package-shipment`；
     - 扩展 `CODE_FIELD_TYPES`。
  3. `waves-frontend/src/lib/schemas/common.ts`：
     - `PackageStatusSchema` 补齐 `CANCELLED`。
  4. `waves-frontend/src/lib/api/inventory.ts` & `use-inventory.ts`：
     - 修复 `confirmPartialOutboundOrder` 类型签名为必传 `ConfirmPartialRequest`；对齐入/出库单 queryKey。
  5. `waves-frontend/src/routes/_authed/transfers/transfer-orders/$code.tsx` & `index.tsx`：
     - `$code.tsx` 完成全面 B2 化；`index.tsx` 处理「导出」死按钮。
  6. `waves-frontend/src/features/common/b2.test.tsx`：
     - 新增 `B2Table` 分页文案与空数据单测，锁死公式不回归。

---

### Phase 1：商品全域 + 库存全域（首期业务重点，预计 3–4 天）

> 覆盖用户点名的 **SPU、SKU、出库单** 与 **仓库管理**，一次打通商品中心与仓库库存两大基础域。

#### 1A. 商品全域（纯前端改造，后端接口全就绪）
- **涉及路由**：`goods/{index,$id,spus/index,spus/$code,skus/index,skus/$code,categories,attribute-defs,attribute-groups}`。
- **涉及 API/Schema/Dialog**：`lib/api/goods.ts`、`lib/schemas/goods.ts`、`lib/queries/use-goods.ts`、`features/goods/{spu-dialog,sku-dialog,attribute-group-dialog}.tsx`，新增 `goods-dialog.tsx`（建品/关联 SKU）、`bundle-sku-dialog.tsx`（组合 SKU 创建）。
- **重点交付**：
  - 全部 9 页切换为轻量 B2（`B2PageHeader` + `B2Table` + 详情 `InfoCard` / `B2Breadcrumb`）；
  - SPU 列表与详情统一使用支持 Combobox/MultiCombobox 的 `SpuDialog` 编辑（替换旧 `EditDialog` 逗号字符串输入），新增 `PUT /api/spu/{id}/status` 启停切换，SPU 详情展示下属 SKU 列表（调 `GET /api/sku/by-spu/{spuCode}`）；
  - SKU 列表与详情保留导入/导出并补齐「创建组合 SKU」（`POST /api/sku/bundle`）、「调价」（`PUT /api/sku/{id}/price`）及全链路 `DocRef`；
  - Goods 列表与详情补齐「建品」（`POST /api/goods`）、「上下架/停售」（`PUT /api/goods/{id}/status`）、「关联/换绑 SKU」（`PUT /api/goods/{id}/link-sku`）；
  - 类目、属性定义、属性组 B2 化（类目父级改用 Combobox）。

#### 1B. 库存全域（含仓库管理 + 出库单 + 入库单）
- **后端（`waves-inventory`）**：
  - `InboundOrderRepository` / `InMemoryInboundOrderRepository` / `JpaInboundOrderRepository`、`InboundOrderService`、`InboundOrderController`：新增 `findByStatusIn` + `countByStatus`，暴露 `GET /api/inbound-order/stats` 与 `?status=` 多值筛选；
  - `OutboundOrderRepository` / `InMemoryOutboundOrderRepository` / `JpaOutboundOrderRepository`、`OutboundOrderService`、`OutboundOrderController`：同理暴露 `GET /api/outbound-order/stats` 与 `?status=` 多值筛选；
  - 补全 `InboundOrderServiceTest` / `OutboundOrderServiceTest` 中对 `stats` 与 `statuses` 筛选的单元测试。
- **前端**：
  - `sidebar.tsx` 库存组新增「仓库管理」`/inventory/warehouses`；
  - **仓库管理 `/inventory/warehouses`**：新建列表页 + `warehouse-dialog.tsx`（新建 `POST /api/warehouse`、编辑 `PUT /code/{warehouseCode}`、仓库类型筛选）；
  - **出库单列表 & 详情**：4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + **「手工新建出库单」弹窗**（仓库 Combobox + SKU 明细行）+ 详情页 **「部分确认」填写明细数量弹窗**（正确提交 `ConfirmPartialRequest`）+ 来源单号 `DocRef`；
  - **入库单列表 & 详情**：4 列 `KpiCard` + 状态 `FilterChips` + `B2Table` + **「手工新建入库单」弹窗** + 来源单号 `DocRef`；
  - **库存查询 `/inventory`**：轻量 B2 + 质检冻结（`quality-hold`）/ 质检释放（`quality-release`）/ 库存调整（`adjustment`）操作弹窗；
  - **库存日志 `/inventory/transactions`**：轻量 B2 + `DocRef`。

---

### Phase 2：采购全域 + 订单全域（预计 3–4 天）

#### 2A. 采购全域
- **后端（`waves-purchase`）**：
  - `PurchaseOrder`、`ReceiveOrder`、`PurchaseReturn` 三条单据链分别补齐 `findByStatusIn` + `countByStatus`（InMemory / JPA 双实现）、`GET /stats` 与 `?status=` 多值筛选，并补对应 Service 单元测试。
- **前端**：
  - `sidebar.tsx` 采购组新增「采购退货」`/purchase/returns`；
  - **供应商 `/purchase/suppliers`**：轻量 B2 + 新建/编辑供应商弹窗（`POST /api/supplier`、`PUT /code/{supplierCode}`）；
  - **采购单（列表/详情）**：模式 A 四件套 + 新建采购单 / 草稿编辑采购单弹窗（`POST`/`PUT`）+ 提交/确认/发运/取消 + 快捷创建收货单；
  - **收货单（列表/详情）**：模式 A 四件套 + 新建收货单弹窗（基于采购单拉取待收明细）+ 确认收货 + `DocRef`；
  - **采购退货（列表/详情，全新）**：模式 A 四件套 + 新建退货单（关联采购单/收货单）+ 提交/确认退货 + 出库单 `DocRef`。

#### 2B. 订单全域
- **后端（`waves-order`）**：
  - `SalesOrder`、`FulfillmentOrder`、`Package` 三条单据链分别补齐 `findByStatusIn` + `countByStatus`（InMemory / JPA 双实现）、`GET /stats` 与 `?status=` 多值筛选，并补对应 Service 单元测试。
- **前端**：
  - **销售订单（列表/详情）**：模式 A 四件套 + **手工建单弹窗**（`POST /api/sales-order`，含平台、收件人信息与 SKU 明细）+ 确认/取消/创建履约；
  - **履约订单（列表/详情）**：模式 A 四件套 + 拣货/取消/创建包裹 + `DocRef`；
  - **包裹（列表/详情）**：模式 A 四件套 + 称重/打包/交接物流 + `DocRef`。

---

### Phase 3：物流全域 + 结算全域 + 任务中心与订单同步（预计 3–4 天）

#### 3A. 物流全域
- **后端（`waves-logistics`）**：
  - `Shipment`、`MultiPackageShipment` 补齐 `findByStatusIn` + `countByStatus`（InMemory / JPA 双实现）、`GET /stats` 与 `?status=` 多值筛选；`waves-logistics` 当前无单元测试，借机补齐核心单测（对齐 `roadmap.md` 阶段 2）。
- **前端**：
  - `sidebar.tsx` 物流组新增「多包裹货件」`/logistics/multi-package-shipments`；
  - **物流渠道 `/logistics/channels`**：轻量 B2 + 新建/编辑渠道弹窗；
  - **运费模板 `/logistics/freight-templates`**：轻量 B2 + 新建/编辑运费模板弹窗（分区/首重续重规则）；
  - **运单（列表/详情）**：模式 A 四件套 + 面单/揽收/完成/事件上报/异常处理 + 轨迹表 B2 化；
  - **多包裹货件（列表/详情，全新）**：模式 A 四件套 + 发运（`dispatch`）+ 按箱签收（`deliver-box`）+ 关联调拨履约 `DocRef`。

#### 3B. 结算全域
- **后端（`waves-settlement`）**：
  - `SettlementOrder` 补齐 `GET /api/settlement-order/stats`，并将 `GET /api/settlement-order` 现有的单值 `status: SettlementOrderStatus?` 升级为多值 `List<SettlementOrderStatus>?`（InMemory / JPA 双实现 + 单元测试）。
- **前端**：
  - **结算单（列表/详情）**：模式 A 四件套 + **新建结算单弹窗** + 详情页补齐 **确认 / 对账 / 取消 / 关闭** 全套状态按钮与「登记收付款」入口；
  - **结算明细 `/settlements/items`**：轻量 B2 + `unbilled` / `direction` 筛选 + 手工建明细弹窗；
  - **付款记录 `/settlements/payments`**：轻量 B2 + 登记收付款弹窗 + `DocRef`。

#### 3C. 任务中心、平台订单同步与旧组件退役
- **任务中心 `/tasks`**：换装为轻量 B2（`B2PageHeader` + 分类 `FilterChips` + `B2Table`），完整保留现有两步式导入、在线表格预检查/重导与右下角进度坞。
- **平台订单同步 `/orders/sync`（全新）**：`sidebar.tsx` 订单组新增入口；接入 `GET /api/sync/status` 展示各平台同步状态与游标，提供触发同步按钮（`POST /api/sync/trigger/{platform}`）。
- **旧组件清理**：确认全站零引用后，删除废弃旧组件 `src/components/data-table/data-table.tsx`、`src/components/status-badge/status-badge.tsx`、`src/components/status-badge/sales-status-badge.tsx` 与 `src/features/common/edit-dialog.tsx`。

---

## 六、工程规范与每期验收标准

1. **后端验收**：
   - 每个新增 `/stats` 与 `?status=` 筛选均须同时实现 `InMemory*Repository` 与 `Jpa*Repository`（注意 JPA JPQL `IN :statuses` 空集合保护，InMemory 注意倒序分页与 `PageImpl` 一致性）。
   - 修改服务后须通过对应模块单测：`./mvnw -f <module>/pom.xml install -DexcludedGroups=integration`（确保不依赖已有单测回归）。
   - 若不涉及 `clients/*-client` 改动则无需重装 client；若新增共享 DTO 至 `waves-common`，须先 `./mvnw -f waves-common/pom.xml install -DskipTests`。
2. **前端验收**：
   - 所有新增/修改的响应 Zod schema 必须使用 `.strict()`；分页查询使用 `usePagedQuery`（保持 `keepPreviousData` 与 URL 分页参数），带状态筛选时将 `statuses` 纳入 `queryKey` 防止缓存串页。
   - 只经网关 `/api/*` 访问，不硬编码服务端口。
   - 每期完成执行全套校验：`cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test && pnpm build`。
3. **联调闭环**：
   - Phase 1 完成后，使用 `docker compose up -d`（`db` profile）在真实页面走通「新建仓库 → 创建 SPU/SKU（含组合 SKU）/建品关联 → 手工建出库单 → 部分确认 → 全部确认 → 库存余量核对」闭环并截图留证。

---

## 七、已确认评审结论（2026-11-22）

1. **PR 拆分粒度**：Phase 1 拆分为 2 个独立 PR——**PR 1（Phase 0 底座加固 + Phase 1B 库存全域含仓库管理/出库单/入库单）** 与 **PR 2（Phase 1A 商品全域含 SPU/SKU/Goods/类目/属性）**，控制每笔 PR 体积并加快评审合入。
2. **后端 `/stats` 公共 DTO 复用**：在 `waves-common` 抽取通用 `StatusStatsResponse(total, byStatus, extra)` 供库存/采购/订单/物流/结算 5 个服务直接复用。
3. **辅助分析/试算接口**：采用轻量弹窗/页签方案——采购成本分析（`/api/purchase-analysis/*`）随 Phase 2 采购域做轻量页签/抽屉，运费试算（`POST /api/freight/calculate`）随 Phase 3 物流运费模板页做轻量弹窗。
