// @vitest-environment jsdom
import { resetAuthForTest, setAuthUser } from "@/lib/auth/auth-store"
import type { AuthUser } from "@/lib/schemas/auth"
import { Route as IndexRoute } from "@/routes/index"
import { Route as LoginRoute } from "@/routes/login"
import { QueryClient } from "@tanstack/react-query"
import {
  createMemoryHistory,
  createRootRouteWithContext,
  createRoute,
  createRouter,
} from "@tanstack/react-router"
import { afterEach, describe, expect, it, vi } from "vitest"

const adminUser: AuthUser = {
  userCode: "U-ADMIN",
  username: "admin",
  displayName: "系统管理员",
  roles: ["ADMIN"],
  permissions: ["*"],
}

const emptyUser: AuthUser = {
  userCode: "U-EMPTY",
  username: "guest",
  displayName: "无权限用户",
  roles: [],
  permissions: [],
}

function createTestRouter(initialEntry = "/dashboard") {
  const queryClient = new QueryClient()
  const rootRoute = createRootRouteWithContext<{ queryClient: QueryClient }>()()

  const indexRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/",
    beforeLoad: IndexRoute.options.beforeLoad,
  })

  const loginRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/login",
    validateSearch: LoginRoute.options.validateSearch,
    beforeLoad: LoginRoute.options.beforeLoad,
  })

  const dashboardRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/dashboard",
  })

  const goodsRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/goods",
  })

  const forbiddenRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/403",
  })

  const salesOrdersRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/orders/sales-orders",
  })

  const routeTree = rootRoute.addChildren([
    indexRoute,
    loginRoute,
    dashboardRoute,
    goodsRoute,
    forbiddenRoute,
    salesOrdersRoute,
  ])

  return createRouter({
    routeTree,
    context: { queryClient },
    history: createMemoryHistory({ initialEntries: [initialEntry] }),
    defaultPreload: "intent",
  })
}

afterEach(() => {
  vi.restoreAllMocks()
  resetAuthForTest()
})

describe("路由 redirect 与 preloadRoute 回归测试", () => {
  it("已登录管理员 preload '/' 不会死循环且正确预加载 /dashboard", async () => {
    setAuthUser(adminUser)
    const router = createTestRouter("/dashboard")
    await router.load()

    const matches = await router.preloadRoute({ to: "/" })
    expect(matches?.some((m) => m.routeId === "/dashboard")).toBe(true)
  })

  it("已登录无权限用户 preload '/' 不会死循环且正确预加载 /403", async () => {
    setAuthUser(emptyUser)
    const router = createTestRouter("/dashboard")
    await router.load()

    const matches = await router.preloadRoute({ to: "/" })
    expect(matches?.some((m) => m.routeId === "/403")).toBe(true)
  })

  it("已登录用户 preload 带 query 的 '/login' 不会死循环", async () => {
    setAuthUser(adminUser)
    const router = createTestRouter("/dashboard")
    await router.load()

    const matches = await router.preloadRoute({
      to: "/login",
      search: { redirect: "/orders/sales-orders?page=2" },
    })
    expect(matches?.some((m) => m.routeId === "/login")).toBe(true)
  })

  it("正常导航 '/' 按权限跳转至 /dashboard 或 /403", async () => {
    setAuthUser(adminUser)
    const adminRouter = createTestRouter("/login")
    await adminRouter.navigate({ to: "/" })
    await vi.waitFor(() => {
      expect(adminRouter.state.location.pathname).toBe("/dashboard")
    })

    setAuthUser(emptyUser)
    const emptyRouter = createTestRouter("/login")
    await emptyRouter.navigate({ to: "/" })
    await vi.waitFor(() => {
      expect(emptyRouter.state.location.pathname).toBe("/403")
    })
  })

  it("正常导航 '/login' 在已登录时按 redirect 参数保留 query 跳转", async () => {
    setAuthUser(adminUser)
    const router = createTestRouter("/dashboard")
    await router.load()

    await router.navigate({
      to: "/login",
      search: { redirect: "/orders/sales-orders?page=2" },
    })
    await vi.waitFor(() => {
      expect(router.state.location.pathname).toBe("/orders/sales-orders")
      expect(router.state.location.searchStr).toBe("?page=2")
    })
  })
})
