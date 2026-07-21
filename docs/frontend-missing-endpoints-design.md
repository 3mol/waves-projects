# 前端补齐：编辑 / 查看 / 商品多属性配置

## Context

当前前端只接了基础列表 + 创建（`/goods/spus`、`/goods/skus` 等）。后端很多能力没暴露到 UI：

- **编辑接口**：基本所有 PUT 接口都没接，改名字 / 改分类 / 改规格都要直连 DB
- **详情/查看页**：SPU、SKU、订单等没有详情页，看不到明细（属性、变体、子项）
- **商品多属性配置**：AttributeDef、AttributeGroup 后端已建模，SPU 绑定属性、SKU 填变体值的链路在 UI 上完全缺失

本设计规划三件事一起落地：表单基建（RHF + Zod + toast）、列表改造 + 详情页新建、商品多属性闭环。**依赖 `pagination-design.md` 先把 list 接口切到分页**（前端分页器才能用）。

## 目标 / 非目标

### 目标
- 加表单基建依赖 + 通用 EditDialog 组件
- 所有可编辑实体的列表页支持"编辑"操作（弹窗提交 PUT）
- SPU/SKU 有详情页，能看到所有字段
- 商品多属性配置闭环：`/goods/attributes` 管理定义，SPU 详情绑定属性，SKU 详情填变体值

### 非目标
- 订单/采购单/履约单明细行编辑（工作流驱动，需独立设计）
- 列表筛选 / 搜索（依赖后端 query DSL，本次不做）
- 批量操作（批量上下架、批量改分类等）
- 列表列自定义、导出 Excel

## 已定的范围

| 决策 | 选定 | 理由 |
|---|---|---|
| 表单库 | **react-hook-form + @hookform/resolvers** | 与现有 Zod schema 无缝；shadcn 生态首选 |
| toast 库 | **sonner** | shadcn 官方推荐，样式一致 |
| 编辑入口 | **行内"编辑"按钮 → 弹 EditDialog** | 列表页保持轻量；详情页另有 inline 编辑 |
| 详情页形态 | **独立路由 `/goods/spus/$code`** | URL 可分享、可刷新；比 Drawer 重但更标准 |
| 多属性管理页 | **独立路由 `/goods/attributes`** | AttributeDef/Group 是全局配置，不属于某个 SPU |
| 软删除 | **不加** | FK 约束已处理引用，硬删除即可 |
| 订单等单据 | **不接编辑** | 工作流驱动，改字段要走 transition 接口 |
| 不可编辑实体 | append-only 流水 / 状态单据 | 见下面 SKIP 清单 |

## 设计

### 1. 表单基建

#### 1.1 依赖（`waves-frontend/package.json`）

```bash
pnpm add react-hook-form @hookform/resolvers sonner
```

#### 1.2 通用 schema 工具

**新建**：`waves-frontend/src/lib/schemas/common.ts`

```typescript
import { z } from 'zod'

export const pageSchema = <T extends z.ZodTypeAny>(item: T) =>
  z.object({
    content: z.array(item),
    total: z.number().int(),
    page: z.number().int(),
    size: z.number().int(),
  })

export const paginationParamsSchema = z.object({
  page: z.number().int().min(0).default(0),
  size: z.number().int().min(1).max(100).default(20),
})
```

#### 1.3 toast 容器

**新建**：`waves-frontend/src/components/ui/sonner.tsx`

```typescript
import { Toaster as Sonner } from 'sonner'
export function Toaster() {
  return <Sonner position="top-right" richColors />
}
```

挂在 root route（`src/routes/__root.tsx`）。

#### 1.4 通用编辑对话框

**新建**：`waves-frontend/src/features/common/edit-dialog.tsx`

接口约定：
```typescript
interface EditDialogProps<T extends z.ZodTypeAny, V extends z.infer<T>> {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  schema: T                          // Zod schema for the form
  defaultValues: V                   // 当前值
  onSubmit: (values: V) => Promise<void>
  fields: FieldConfig[]              // 字段配置（name / label / type）
}
```

内部用 RHF + zodResolver；提交成功后 `toast.success('已保存')` + 调用 `queryClient.invalidateQueries`。

#### 1.5 数据表分页栏

**改**：`waves-frontend/src/components/data-table/data-table.tsx`

- 加底部 Pagination 组件（shadcn 已有 `<Pagination />`）
- size 选择器：10 / 20 / 50 / 100
- "总数：N"
- 分页状态绑定到 URL search params（TanStack Router `useSearch`）

### 2. 列表页改造（每个实体）

每个列表页（举例 `/goods/spus`）：
- query key 加分页参数：`useQuery({ queryKey: ['spus', { page, size }], queryFn: ... })`
- 表格右上角"新建"按钮（沿用现有 CreateDialog）
- 每行加"编辑"按钮（弹 EditDialog）+ "查看"按钮（跳详情页）
- 表格底部显示分页栏

涉及路由（8 个列表页）：
- `/goods/spus`、`/goods/skus`、`/goods/categories`、`/goods/brands`、`/goods/suppliers`
- `/inventory/inventories`、`/inventory/warehouses`
- `/logistics/channels`、`/tasks`

### 3. 详情页（新建）

| 路由 | 内容 |
|---|---|
| `/goods/spus/$code` | SPU 基础信息 + 已绑定属性列表（可增删）+ 关联 SKU 列表 |
| `/goods/skus/$code` | SKU 基础信息 + 变体属性值（颜色=红、尺码=L） |
| `/goods/attributes` | AttributeDef 列表 + 编辑（name/type/options）|
| `/goods/attribute-groups` | AttributeGroup 列表 + 编辑（name + 勾选 attributeCodes） |

### 4. 商品多属性配置闭环

#### 4.1 后端补接口（若缺）

需 grep `waves-goods` 现有 Controller 确认；缺的补上：

- **SPU 绑定属性**：
  - `POST /api/goods/spus/code/{code}/attributes/{attrCode}` —— 绑定
  - `DELETE /api/goods/spus/code/{code}/attributes/{attrCode}` —— 解绑
- **SKU 变体值**：在 `Update<Sku>Request` 加 `attributes: Map<String, String>` 字段
- **AttributeDef / AttributeGroup CRUD**：现有 controller 应当已存在，验证即可

#### 4.2 前端属性管理页

`/goods/attributes`：
- 表格列：code、name、type（TEXT/NUMBER/SELECT）、options（SELECT 时展开）
- "新建"/"编辑"按钮 → 弹 Dialog（用 RHF）
- 删除按钮 → 确认弹窗 → DELETE

`/goods/attribute-groups`：
- 表格列：code、name、attributeCodes（chip 显示）
- "新建"/"编辑"按钮 → 弹 Dialog，attributes 用 MultiSelect

#### 4.3 SPU 详情接入属性

`/goods/spus/$code` 详情页里一个区段：
- 标题："已绑定属性"
- 列表显示已绑定的 AttributeDef（name + type）
- "添加属性"按钮 → 弹 MultiSelect（从所有 AttributeDef 里勾选未绑定的）
- 每行右侧"解绑"按钮

#### 4.4 SKU 详情接入变体

`/goods/skus/$code` 详情页：
- 基于 SPU 已绑定的属性，展示一个表单（label + input）
- 用户填值（颜色=红、尺码=L）
- 提交 → PUT `/api/goods/skus/code/{code}` 带 `attributes` 字段

## SKIP 清单（不接编辑的实体）

| 实体 | 模块 | 原因 |
|---|---|---|
| InventoryTransaction | inventory | append-only 流水 |
| ShipmentEvent | logistics | append-only 事件流 |
| SettlementItem | settlement | append-only 结算明细 |
| Payment | （如有） | 财务单据，状态驱动 |
| InboundOrder / OutboundOrder / ReceiveOrder | inventory | 工作流单据 |
| PurchaseOrder / SalesOrder / FulfillmentOrder | purchase / order | 工作流单据 |
| Package / Box / Shipment / TransferOrder | logistics / transfer | 工作流单据 |

这些实体只接"查看"，不接"编辑"。状态变更走专门接口（confirm/cancel 等）。

## 实施阶段

### Phase D：表单基建（~1 天）
- 加 3 个依赖
- 新建 `schemas/common.ts`
- 新建 `components/ui/sonner.tsx` + 挂到 root route
- 新建 `features/common/edit-dialog.tsx`
- 改 `data-table.tsx` 加分页栏
- 独立 PR，不动业务页面

### Phase E：列表改造 + 详情页（~3 天）
- E.1：8 个列表页改造（加分页 query + 编辑按钮 + 查看按钮）
- E.2：SPU/SKU 详情页新建
- 可按模块拆 2-3 个 PR

### Phase F：商品多属性闭环（~2 天）
- F.1：后端补 SPU 绑定属性接口（若缺）
- F.2：前端 `/goods/attributes` + `/goods/attribute-groups` 页面
- F.3：SPU 详情接属性绑定 / SKU 详情接变体值
- 依赖 Phase E 的 SPU/SKU 详情页

> Phase D / E / F 都依赖 `pagination-design.md` 的 Phase A + B 先落地。

## 关键文件

### 后端（仅 Phase F.1 可能需要）
- `waves-goods/src/main/kotlin/.../controller/SpuController.kt`（可能加绑定接口）
- `waves-goods/src/main/kotlin/.../controller/SkuController.kt`（Update DTO 加 attributes 字段）

### 前端
- `waves-frontend/package.json`（加 3 个依赖）
- `waves-frontend/src/lib/schemas/common.ts`（新建）
- `waves-frontend/src/components/ui/sonner.tsx`（新建）
- `waves-frontend/src/features/common/edit-dialog.tsx`（新建）
- `waves-frontend/src/components/data-table/data-table.tsx`（改）
- `waves-frontend/src/routes/`（多个新路由文件）
- `waves-frontend/src/routes/__root.tsx`（挂 `<Toaster />`）

## 验证

### 后端
- 仅当 Phase F.1 加了新接口时需要：
  - `./mvnw -pl waves-goods clean install`
  - `./scripts/happy-path.sh` 22/22 通过

### 前端
1. `cd waves-frontend && pnpm install && pnpm dev`
2. **分页**：访问 `/goods/spus`，能看到分页栏，翻页 / 切 size 正常
3. **编辑**：点行"编辑"→ 改字段 → 提交 → toast 显示"已保存" → 表格自动 refresh 显示新值
4. **详情**：点"查看"→ 跳详情页 → URL 可直接刷新访问
5. **属性管理**：`/goods/attributes` 能 CRUD AttributeDef，`/goods/attribute-groups` 能 CRUD AttributeGroup
6. **SPU 绑定**：SPU 详情页能添加/解绑属性，列表实时更新
7. **SKU 变体**：SKU 详情页能填变体值并保存
8. **回归**：现有创建/列表功能仍正常

### 类型校验
- `pnpm tsc --noEmit` —— 无类型错误
- `pnpm biome check` —— 无 lint 错误

## 已知权衡

- **不接订单明细行编辑**：SalesOrder/PurchaseOrder 的 items 改动涉及库存校验、价格重算等业务逻辑，不能简单 PUT。本次只做"查看"，编辑留后续工作流改造。
- **编辑用弹窗而非行内编辑**：行内编辑体验更轻，但实现复杂（每行一个 form state）。弹窗版本可复用 EditDialog 组件，开发成本低 60%。
- **属性管理独立路由**：可以放 SPU 详情页内做 inline 管理，但 AttributeDef 是全局配置，独立路由更清晰。
- **toast 用 sonner 而非 react-hot-toast**：shadcn 体系内 sonner 是默认推荐，样式与现有 Dialog/Button 一致。

## 不在本次范围

- 订单 / 采购单 / 履约单明细行编辑（工作流驱动）
- 列表搜索 / 筛选 / 自定义列
- 批量操作（上下架、批量改分类）
- 文件上传（图片、附件）
- 国际化（i18n）
- 暗色主题适配（视后续需求）
