import { findFirstPermittedRoute } from "@/components/layout/nav-config"
import { initAuth } from "@/lib/auth/auth-store"
import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/")({
  beforeLoad: async () => {
    const user = await initAuth()
    if (!user) {
      throw redirect({ to: "/login" })
    }
    const target = findFirstPermittedRoute(user)
    throw redirect({ to: target === "/" ? "/403" : target })
  },
})
