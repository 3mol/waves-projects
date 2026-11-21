---
trigger: glob
globs: "**/waves-frontend/**"
---

# 前端开发规则（`waves-frontend/`）

## 1. 工程定位与环境

- `waves-frontend/` 是独立 pnpm 工程（非 Maven 模块），覆盖 7 个业务域 + 任务中心（含 Storybook 8 调试台）；技术栈与依赖清单以 `waves-frontend/package.json` 为准（架构见 `docs/frontend-architecture-design.md`）。
- **版本约束**：本地研发与 CI 使用 **Node.js 22 + pnpm 11**（对齐 `waves-frontend/pnpm-workspace.yaml` 的 `allowBuilds`）；`waves-frontend/Dockerfile` 当前仍为 Node 20 + pnpm 9.15（跨环境变更时注意差异）。

## 2. 常用命令

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev            # 监听 127.0.0.1:5173，/api 代理到网关 :8080
pnpm typecheck      # tsc -b --noEmit
pnpm lint           # biome check .
pnpm test           # vitest run
pnpm build          # vite build
pnpm build:check    # vite build && tsc -b --noEmit
pnpm storybook      # Storybook 8（:6006）
```

## 3. 编码与验证约定

- **一律走网关**：开发态由 Vite 代理 `/api/*` 到 `:8080`，生产态由 Nginx 反代，禁止在前端代码硬编码任何后端服务端口。
- **Zod 契约校验**：API 响应 schema 使用 `.strict()` 对齐后端 DTO，避免后端字段漂移被静默吞掉。
- **列表与路由状态**：分页查询保持 `keepPreviousData` 防止翻页闪烁，并将分页/筛选条件同步到 URL search params（TanStack Router）。
- **提交前必跑**：修改前端代码后运行 `pnpm typecheck && pnpm lint && pnpm test`。
