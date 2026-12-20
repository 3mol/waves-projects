import { DemoConsolePage } from "@/features/demo/demo-console-page"
import { hasPermission, initAuth } from "@/lib/auth/auth-store"
import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/demo")({
  beforeLoad: async () => {
    const user = await initAuth()
    if (!hasPermission("demo:view", user)) {
      throw redirect({ to: "/403" })
    }
  },
  component: DemoConsolePage,
})
