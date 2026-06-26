import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/purchase/")({
  beforeLoad: () => {
    throw redirect({ to: "/purchase/purchase-orders" })
  },
})
