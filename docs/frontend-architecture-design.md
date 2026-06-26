# 前端架构设计文档（waves-frontend）

## Context

当前仓库已落地 **9 个后端服务**（goods / order / settlement / purchase / inventory / transfer /
logistics / base / gateway），共暴露 **27 条 gateway 路由**（详见
`waves-gateway/src/main/resources/application.properties`），覆盖商品、库存、采购、订单、履约、物流、结算、调拨等业务域。
**所有交互界面缺失**——目前只能通过 `test-api.sh`、`transfer-test.sh` 等脚本验证流程，运营、仓储、客服等角色没有可用的可视化工具。

**目标**：在仓库内新增 `waves-frontend/` 模块（非 Maven 子模块），承载**后台管理系统**（admin
panel），覆盖商品、库存、采购、订单、物流、结算、调拨 7 大业务域的日常运营操作。本前端定位为**内部运营工具**
，不做 C 端商城、不做 SEO。

**非目标**：

- 不实现 C 端商城（若未来要做，独立立项 Next.js 项目）
- 不实现移动端（内部工具桌面优先）
- 不做实时大屏（数据可视化作为后续 stats 模块的展示层，不在本次范围）

---

## 关键决策（2026-06-26 已确认）

| 维度     | 选择                                     | 理由                                                 |
|--------|----------------------------------------|----------------------------------------------------|
| 业务定位   | 后台管理（运营/仓储/客服）                         | 表格、表单、状态机驱动；SEO 不重要                                |
| 渲染模式   | **Vite SPA**（CSR）                      | 后台无需 SSR/SSG；部署只需静态托管 + Nginx 反代；无 Node 运行时        |
| 语言     | TypeScript（`strict: true`）             | 与后端 Kotlin 的类型建模一脉相承                               |
| FP 强度  | **轻量 FP**（Remeda + 原生 TS）              | 数据变换用 pipe；错误处理走 try/catch；不引入 fp-ts/Effect        |
| 代码位置   | 仓库内新增 `waves-frontend/`（不进父 `pom.xml`） | 与后端同仓库统一版本管理；Maven reactor 不污染                     |
| 包管理    | pnpm                                   | 快、省磁盘、为未来 monorepo 留余地                             |
| UI 组件库 | shadcn/ui（基于 Radix UI）                 | 代码直接 copy 进项目、零运行时依赖、完全可改                          |
| 路由     | TanStack Router                        | 类型安全的 search params（筛选器场景极友好）、与 TanStack Query 同家族 |
| 服务端状态  | TanStack Query v5                      | 后台 CRUD 核心；缓存、失效、乐观更新开箱即用                          |
| 客户端状态  | Zustand                                | 比 Redux 轻；处理筛选器、抽屉开关等 UI 状态                        |
| 表格     | TanStack Table v8（headless）            | 后台灵魂；排序/筛选/分页完全可控                                  |
| 表单     | React Hook Form + Zod                  | Zod schema 同时驱动表单校验和 API 类型                        |
| 样式     | Tailwind CSS v4                        | 配合 shadcn/ui 是现代默认                                 |
| HTTP   | 原生 `fetch`                             | 无需 axios/ky                                        |
| 代码质量   | Biome（替代 ESLint + Prettier）            | 比 ESLint+Prettier 快 10×，2026 事实标准                  |
| 测试     | Vitest + Testing Library + Playwright  | 对齐后端"测试金字塔"理念                                      |

---

## 技术栈版本锚点

| 包                             | 版本     | 备注                          |
|-------------------------------|--------|-----------------------------|
| `vite`                        | ^7     | Turbopack 替代品，开发服务器极快       |
| `react` / `react-dom`         | ^19    | Actions、`useFormState` 等新特性 |
| `@tanstack/react-router`      | ^1     | 文件路由 + 类型安全 search params   |
| `@tanstack/react-query`       | ^5     | 服务端状态                       |
| `@tanstack/react-table`       | ^8     | headless 表格                 |
| `zustand`                     | ^5     | 客户端 UI 状态                   |
| `react-hook-form`             | ^7     | 表单引擎                        |
| `zod`                         | ^3     | 运行时校验 + 类型推导                |
| `remeda`                      | ^2     | 函数式数据变换工具                   |
| `tailwindcss`                 | ^4     | 原子化 CSS                     |
| `@biomejs/biome`              | ^1     | lint + format 一体            |
| `vitest` / `@playwright/test` | latest | 单测 + E2E                    |

> 锁定在 `package.json` 中；`pnpm-lock.yaml` 保证可复现构建。

---

## 目录结构

```
waves-frontend/                      # 不进父 pom.xml，独立 pnpm 工程
├── public/
├── src/
│   ├── main.tsx                     # 应用入口
│   ├── router.tsx                   # TanStack Router 实例
│   ├── routeTree.gen.ts             # @tanstack/router-cli 自动生成（勿手改）
│   ├── routes/                      # 文件路由
│   │   ├── __root.tsx               # 全局 layout： sider + header + outlet
│   │   ├── login.tsx                # 登录页（公开）
│   │   └── _authed/                 # 路由组：已认证（下划线前缀不进 URL）
│   │       ├── index.tsx            # 仪表盘首页
│   │       ├── goods/               # 对应 waves-goods
│   │       │   ├── index.tsx        # 商品列表
│   │       │   ├── $id.tsx          # 商品详情（$ 表示动态参数）
│   │       │   └── new.tsx          # 新建商品
│   │       ├── inventory/           # 对应 waves-inventory
│   │       │   ├── warehouses/
│   │       │   ├── index.tsx        # 库存查询
│   │       │   ├── inbound-orders/
│   │       │   └── outbound-orders/
│   │       ├── purchase/            # 对应 waves-purchase
│   │       │   ├── suppliers/
│   │       │   ├── orders/
│   │       │   ├── receive-orders/
│   │       │   └── returns/
│   │       ├── orders/              # 对应 waves-order
│   │       │   ├── sales-orders/
│   │       │   ├── fulfillment-orders/
│   │       │   └── packages/
│   │       ├── logistics/           # 对应 waves-logistics
│   │       │   ├── shipments/
│   │       │   ├── channels/
│   │       │   └── freight-templates/
│   │       ├── settlements/         # 对应 waves-settlement
│   │       │   ├── orders/
│   │       │   ├── items/
│   │       │   └── payments/
│   │       └── transfers/           # 对应 waves-transfer
│   │           ├── orders/
│   │           └── boxes/
│   ├── lib/
│   │   ├── api/                     # 按领域拆分的 typed API 客户端
│   │   │   ├── client.ts            # fetch 封装：统一 ResponseDto<T> 解包、错误抛出
│   │   │   ├── goods.ts
│   │   │   ├── inventory.ts
│   │   │   └── ...                  # 每个后端模块一个文件
│   │   ├── queries/                 # TanStack Query hooks
│   │   │   ├── use-goods.ts
│   │   │   ├── use-inventory.ts
│   │   │   └── ...
│   │   ├── stores/                  # Zustand stores（UI 状态）
│   │   │   ├── auth-store.ts
│   │   │   └── ui-store.ts
│   │   ├── schemas/                 # Zod schemas（与后端 DTO 一一对应）
│   │   │   ├── goods.ts
│   │   │   ├── inventory.ts
│   │   │   └── ...
│   │   ├── hooks/                   # 通用 hooks
│   │   └── utils/                   # Remeda helpers、format、constants
│   ├── components/
│   │   ├── ui/                      # shadcn/ui 生成的组件（button/dialog/...）
│   │   ├── data-table/              # TanStack Table 业务封装
│   │   ├── form/                    # RHF + Zod 字段封装
│   │   ├── layout/                  # sider、header、breadcrumb
│   │   └── status-badge/            # 状态机通用徽章（订单/采购/物流状态）
│   └── features/                    # 跨切面 feature 模块（如批量导入导出）
├── tests/
│   ├── unit/                        # Vitest 单元测试（utils、hooks、schemas）
│   └── e2e/                         # Playwright 端到端（关键流程）
├── index.html
├── vite.config.ts                   # dev proxy 配置（见下文）
├── tailwind.config.ts
├── biome.json
├── tsconfig.json
├── pnpm-lock.yaml
└── package.json
```

---

## 前端模块 ↔ 后端服务映射

依据 `waves-gateway/src/main/resources/application.properties` 的真实路由：

| 前端路由组          | 后端服务             | 后端端口 | 涉及 gateway 路由                                                                                                 |
|----------------|------------------|------|---------------------------------------------------------------------------------------------------------------|
| `/goods`       | waves-goods      | 8081 | `/api/goods`、`/api/spu`、`/api/sku`、`/api/category`、`/api/attr-def`、`/api/attr-group`                          |
| `/inventory`   | waves-inventory  | 8086 | `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order`                                  |
| `/purchase`    | waves-purchase   | 8085 | `/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis`    |
| `/orders`      | waves-order      | 8082 | `/api/sales-order`、`/api/fulfillment-order`、`/api/package`                                                    |
| `/logistics`   | waves-logistics  | 8088 | `/api/shipment`、`/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/multi-package-shipment` |
| `/settlements` | waves-settlement | 8083 | `/api/settlement-item`、`/api/settlement-order`、`/api/payment`                                                 |
| `/transfers`   | waves-transfer   | 8087 | `/api/transfer-order`、`/api/box`                                                                              |

---

## 与后端集成

### 开发环境：Vite dev proxy

```ts
// vite.config.ts
import {defineConfig} from "vite"
import react from "@vitejs/plugin-react"

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      "/api": {
        target: "http://localhost:8080", // waves-gateway
        changeOrigin: true,
      },
    },
  },
})
```

开发期前端 `:5173` → `/api/*` 转发到 gateway `:8080` → 各业务服务。

### 生产环境：Nginx 反代

```nginx
server {
  listen 80;
  root /usr/share/nginx/html;     # pnpm build 输出的 dist/
  location / { try_files $uri /index.html; }   # SPA history fallback
  location /api/ { proxy_pass http://waves-gateway:8080; }
}
```

**前端代码完全无感知**——开发与生产共用 `/api/*` 这个相对路径。

### API 客户端统一封装

所有后端接口返回 `ResponseDto<T>`（`code` / `message` / `data`），在 `lib/api/client.ts` 统一解包：

```ts
// src/lib/api/client.ts
import {z} from "zod"

const ResponseDto = <T extends z.ZodTypeAny>(schema: T) =>
    z.object({code: z.number(), message: z.string(), data: schema})

export class ApiError extends Error {
  code: number
  constructor(code: number, message: string) {
    super(message)
    this.code = code
  }
}

export async function apiGet<T>(
    path: string,
    schema: z.ZodType<T>,
): Promise<T> {
  const res = await fetch(`/api${path}`)
  const json = ResponseDto(schema).parse(await res.json())
  if (json.code !== 200) throw new ApiError(json.code, json.message)
  return json.data as T
}
```

各领域客户端（`goods.ts`、`inventory.ts` 等）基于此封装，每个调用都带 Zod schema 校验——**Zod
是前后端契约的运行时权威**。

---

## 状态管理分层

| 类型                      | 工具                            | 示例               |
|-------------------------|-------------------------------|------------------|
| **服务端状态**（远端数据缓存、失效、重取） | TanStack Query                | 商品列表、订单详情、库存余量   |
| **客户端 UI 状态**（局部交互态）    | Zustand                       | 筛选器折叠、侧栏开关、批量选中行 |
| **URL 状态**（可分享、可刷新）     | TanStack Router search params | 列表分页、排序、筛选条件     |
| **表单临时态**               | React Hook Form               | 新建/编辑表单的 draft 值 |

**核心原则**：能用 URL 表达的状态不用 Zustand；能用 Query 缓存的数据不用本地 state。

---

## FP 使用模式（Remeda 实战）

后台管理的 FP 甜点场景是**表格派生数据、API 响应变形、仪表盘聚合**：

```ts
import {pipe, map, filter, groupBy, pick} from "remeda"

// 1. 仪表盘：按状态分组订单
const ordersByStatus = pipe(
    orders,
    groupBy(o => o.status),
    map.mapValues(group => group.length)
)

// 2. 表格派生列：库存总价值
const tableRows = pipe(
    rawGoods,
    map(g => ({...g, totalValue: g.price * g.stock})),
    filter(r => r.totalValue > 0)
)

// 3. 选择列表：把 SKU 列表转成 select 选项
const skuOptions = pipe(
    skus,
    map(s => ({label: s.code, value: s.id})),
    filter(o => o.value !== "")
)
```

**错误处理仍用原生 `try/catch` + TanStack Query 的 `onError` 回调**——这是"轻量 FP"的边界，不引入
`fp-ts` 的 `Either` / `TaskEither`。

---

## 类型契约策略

后端 `*-client` 模块（如 `waves-goods-client`）的 Feign DTO 是契约源头。**当前阶段**：在前端
`lib/schemas/` 手写 Zod schema 对齐每个 DTO，类型由 `z.infer<>` 推导。

**未来阶段**：当后端接入 springdoc-openapi
后，切换为 [openapi-typescript](https://github.com/openapi-ts/openapi-typescript) 自动生成类型，Zod
schema 由 [zod-from-openapi](https://github.com/astahmer/zod-from-openapi) 生成。前端业务代码不动。

> 与 memory 中记录的 "xxx-client 模块" 模式延续：契约由后端单向输出，前端消费。

---

## 认证与权限

当前后端 gateway 暂未实现鉴权（无 `SecurityWebFilterChain`），所以**前端 v1 只做 mock 登录**：

- `POST /api/base/login`（待 waves-base 实现）换取 JWT，存 `localStorage`
- 所有 `/api/**` 请求经 `lib/api/client.ts` 自动注入 `Authorization: Bearer <token>`
- TanStack Router 的 `beforeLoad` 钩子检查 token，未登录跳 `/login`
- 路由级权限（admin/operator/viewer）通过 `beforeLoad` 校验，权限定义在前端常量

> 后端鉴权落地后，前端无需改动业务代码——仅在 `client.ts` 补充 401 拦截与刷新 token 逻辑。

---

## 测试策略（对齐后端测试金字塔）

| 层次     | 工具                        | 覆盖范围                                                 |
|--------|---------------------------|------------------------------------------------------|
| 单元测试   | Vitest + Testing Library  | utils（Remeda helpers、format）、hooks、Zod schemas、纯函数组件 |
| 组件测试   | Vitest + Testing Library  | 表格、表单、对话框等独立组件                                       |
| E2E 测试 | Playwright                | 关键流程：登录、建商品、锁库存、确认出库、签收、结算                           |
| 视觉回归   | （后续）Storybook + Chromatic | 视觉变更检测                                               |

**E2E 优先级**：与后端 `waves-test` 的集成测试场景一一对应（采购入库、销售履约、订单取消、采购退货、库存质检、库存盘点），形成前后端双层验证网。

---

## 实施阶段

参照 `docs/roadmap.md` 的优先级风格组织。

### 阶段一：基础设施（P0，前置依赖）

**目标**：跑通 Vite dev server + dev proxy + 一个列表页打通全链路。

| 任务                                                                               | 文件                                                             |
|----------------------------------------------------------------------------------|----------------------------------------------------------------|
| 初始化 Vite + React + TS 工程                                                         | `waves-frontend/package.json`、`vite.config.ts`、`tsconfig.json` |
| 装 TanStack Router/Query/Table、Zustand、RHF、Zod、Remeda、Tailwind v4、shadcn/ui、Biome | `waves-frontend/package.json`                                  |
| 配置 dev proxy → `:8080`                                                           | `waves-frontend/vite.config.ts`                                |
| 实现 `lib/api/client.ts`（统一 ResponseDto 解包 + Zod 校验）                               | `waves-frontend/src/lib/api/client.ts`                         |
| 实现 `__root.tsx` 全局 layout（侧栏 + 顶栏）                                               | `waves-frontend/src/routes/__root.tsx`                         |
| Pilot：goods 列表页 + 详情页打通                                                          | `waves-frontend/src/routes/_authed/goods/{index,$id}.tsx`      |

**验收**：启动后端 gateway + goods 服务 → `pnpm dev` → 浏览器访问 `http://localhost:5173/goods`
看到真实商品列表。

### 阶段二：核心业务模块（P1）

按业务复杂度排序，每个模块独立 PR：

| 优先级  | 模块              | 复杂度          | 依赖               |
|------|-----------------|--------------|------------------|
| P1.1 | 商品（goods）       | 中            | 已在 P0 完成         |
| P1.2 | 库存（inventory）   | 低（只读 + 查询）   | waves-inventory  |
| P1.3 | 采购（purchase）    | 高（状态机、多单据联动） | waves-purchase   |
| P1.4 | 订单（orders）      | 高（履约 + 包裹）   | waves-order      |
| P1.5 | 物流（logistics）   | 中（运单 + 轨迹）   | waves-logistics  |
| P1.6 | 调拨（transfers）   | 高（多箱多 SKU）   | waves-transfer   |
| P1.7 | 结算（settlements） | 中            | waves-settlement |

### 阶段三：运营增强（P2）

- 全局搜索（商品编码、订单号、运单号）
- 批量导入导出（CSV/Excel）
- 操作日志审计
- 仪表盘首页（对接未来的 waves-stats）
- 主题切换（light/dark）

### 阶段四：文档收尾（P2）

| 任务                                        | 文件                         |
|-------------------------------------------|----------------------------|
| `waves-frontend/README.md` 启动/构建说明        | `waves-frontend/README.md` |
| 在 `CLAUDE.md` 模块结构里补充 `waves-frontend` 说明 | `CLAUDE.md`                |
| 在 `docs/roadmap.md` 加"前端"章节               | `docs/roadmap.md`          |

---

## 关键文件清单

**新增**：

- `waves-frontend/` 整目录（约 50-100 个文件，详见目录结构）
- `docs/frontend-architecture-design.md`（本文档）

**修改**：

- `CLAUDE.md`（在"Module Structure"补充 `waves-frontend`）
- `docs/roadmap.md`（新增"前端"章节）

**不修改**：

- 父 `pom.xml`（前端不进 Maven reactor）
- 任何后端模块的代码

---

## 与 Maven 构建的关系

`waves-frontend/` 是独立的 pnpm 工程，**不注册到父 `pom.xml`**。

```bash
# 开发
cd waves-frontend && pnpm dev

# 构建（产出 dist/ 静态资源）
cd waves-frontend && pnpm build

# 部署
scp -r waves-frontend/dist/ nginx-server:/usr/share/nginx/html/
```

**未来若要 Maven 一键打包前端资源**（例如把前端打进 gateway 的 static 资源里），再引入
`frontend-maven-plugin`，本文档不动此约定。

---

## 已知权衡

### 1. 选择 Vite SPA 而非 Next.js

**收益**：部署只需静态托管；无 SSR 心智负担；无 Server/Client Component 边界；构建快。

**代价**：首屏需 JS 加载完成才渲染（admin 场景可接受）；无 SEO（admin 不需要）；无服务端数据预取（依赖
TanStack Query 的客户端获取）。

**触发条件**：未来若要做 C 端商城（SEO + 首屏），独立立项 Next.js 项目，本前端不动。

### 2. 选择 Remeda + 原生 TS 而非 fp-ts/Effect

**收益**：学习曲线平缓；任何 TS 工程师上手即写；保留函数式 pipe 风格。

**代价**：错误处理仍是 try/catch（不如 `Either` / `Effect` 类型安全）；无结构化并发；无声明式依赖注入。

**触发条件**：若出现"错误处理散落各处难以治理"或"复杂副作用编排"，再评估引入 `effect`。

### 3. Zod 手写 schema 而非 OpenAPI 自动生成

**收益**：不依赖后端额外基建；前端可立即开工；schema 即文档。

**代价**：前后端契约靠人工对齐；DTO 字段变更需要手动同步。

**触发条件**：后端接入 springdoc-openapi 后，切换到自动生成。

### 4. shadcn/ui 而非 Ant Design / Arco

**收益**：代码 copy 进项目、完全可改；无运行时依赖；Tailwind 原生；不被组件库绑死。

**代价**：缺少 AntD 那种"重业务组件"（如 Form.Login、ProTable）；需要自己基于 Radix primitives 组合。

**触发条件**：若发现大量重复业务组件（如高级筛选表单），沉淀到 `components/business/`，但仍基于
shadcn/ui。

### 5. 路由组 `_authed/` 而非全局 middleware

**收益**：TanStack Router 的 `beforeLoad` 钩子在路由组级别生效，权限校验位置清晰；无需全局拦截器。

**代价**：新增公开路由（如登录、忘记密码）需显式放在 `_authed/` 之外。

**触发条件**：无。

---

## 未来扩展

- **C 端商城**：独立 Next.js 项目，复用 `lib/api/` 与 `lib/schemas/`（可抽到 `waves-shared-frontend/`
  包）
- **移动端 App**：React Native + Expo，复用 `lib/api/` 与 `lib/schemas/`
- **组件库独立**：若 `components/` 沉淀出通用业务组件，抽到 `waves-ui/` 包，发布内部 npm
- **微前端**：若前端膨胀到单 bundle 失控，按业务域拆分 module federation（远期，YAGNI）
