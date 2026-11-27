import { ApiError, setForbiddenHandler, setUnauthorizedHandler } from "@/lib/api/client"
import { clearAuthUser } from "@/lib/auth/auth-store"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { RouterProvider, createRouter } from "@tanstack/react-router"
import { StrictMode } from "react"
import { createRoot } from "react-dom/client"
import { toast } from "sonner"
import { routeTree } from "./routeTree.gen"
import "./index.css"

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 60_000,
      retry: (failureCount, error) => {
        if (error instanceof ApiError && (error.httpStatus === 401 || error.httpStatus === 403)) {
          return false
        }
        return failureCount < 1
      },
      refetchOnWindowFocus: false,
    },
  },
})

const router = createRouter({
  routeTree,
  defaultPreload: "intent",
  context: { queryClient },
})

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router
  }
}

let redirectingToLogin = false

setUnauthorizedHandler((message) => {
  clearAuthUser()
  queryClient.clear()
  const current = router.state.location.href
  if (!router.state.location.pathname.startsWith("/login") && !redirectingToLogin) {
    redirectingToLogin = true
    toast.error(message || "未登录或会话已失效", {
      id: "auth-unauthorized",
    })
    void router
      .navigate({
        to: "/login",
        search: { redirect: current },
        replace: true,
      })
      .finally(() => {
        redirectingToLogin = false
      })
  }
})

setForbiddenHandler((message) => {
  toast.error(message || "无权执行此操作")
})

// biome-ignore lint/style/noNonNullAssertion: Vite 脚手架惯用法，index.html 的 #root 必然存在
createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
)
