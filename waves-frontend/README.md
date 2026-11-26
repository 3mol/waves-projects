# waves-frontend

Waves 电商系统的后台管理前端。Vite + React 19 + TypeScript SPA。

完整架构设计见 [`docs/frontend-architecture-design.md`](../docs/frontend-architecture-design.md)。

## 环境要求

- Node ≥ 22（与 CI / Dockerfile 使用的 Node 22 一致）
- pnpm 11（与 CI / Dockerfile 锁定的 11.9.0 一致，首次安装见下文）

若系统未装 pnpm，使用官方独立安装：

```bash
curl -fsSL https://get.pnpm.io/install.sh | sh -
```

## 开发

```bash
# 1. 启动后端 gateway + waves-goods 服务（见根目录 CLAUDE.md）
#    gateway 暴露在 :8080，goods 暴露在 :8081

# 2. 安装前端依赖
cd waves-frontend
pnpm install

# 3. 启动 dev server（:5173）
pnpm dev
```

打开 http://localhost:5173 ——首页会自动跳转到 `/goods`，可看到真实商品列表。

dev server 通过 `/api/*` 代理到 `http://localhost:8080`（waves-gateway），见 `vite.config.ts`。

## 构建

```bash
pnpm build       # tsc -b && vite build，输出 dist/
pnpm preview     # 本地预览生产构建
```

## 代码质量

```bash
pnpm typecheck   # TypeScript 类型检查
pnpm lint        # Biome 检查
pnpm format      # Biome 自动格式化
```

## 测试

```bash
pnpm test        # Vitest 单元测试
pnpm test:watch  # Vitest watch 模式
```

## 目录速查

| 目录 | 内容 |
|------|------|
| `src/routes/` | 文件路由（TanStack Router 自动生成 `routeTree.gen.ts`） |
| `src/lib/api/` | typed API 客户端（按后端模块拆分） |
| `src/lib/schemas/` | Zod schemas（前后端契约的运行时权威） |
| `src/lib/queries/` | TanStack Query hooks |
| `src/components/ui/` | shadcn/ui 基础组件 |
| `src/components/layout/` | 侧栏、顶栏、layout 辅助组件 |

## 添加 shadcn/ui 组件

项目已配置 `components.json`，可一键添加官方组件：

```bash
npx shadcn@latest add dialog dropdown-menu select
```

## 前后端契约

后端所有 API 返回 `ResponseDto<T>`（`code=200` 表示成功）。前端在 `src/lib/api/client.ts` 统一解包并校验：

- `code !== 200` → 抛 `ApiError`
- Zod schema 校验失败 → 抛 `ApiError`（响应结构不匹配契约）
- 网络错误 → 抛 `ApiError`

新增接口流程：
1. 在 `src/lib/schemas/{module}.ts` 定义 Zod schema（对齐后端 DTO 字段名与类型）
2. 在 `src/lib/api/{module}.ts` 写 API 调用函数（`apiGet` / `apiPost` / `apiPut`）
3. 在 `src/lib/queries/use-{module}.ts` 封装 TanStack Query hook
4. 在 `src/routes/_authed/{module}/` 写页面
