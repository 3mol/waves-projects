import { setForbiddenHandler, setUnauthorizedHandler } from "@/lib/api/client"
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
      retry: 1,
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

setUnauthorizedHandler(() => {
  clearAuthUser()
  queryClient.clear()
  const current = router.state.location.href
  if (!router.state.location.pathname.startsWith("/login") && !redirectingToLogin) {
    redirectingToLogin = true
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
