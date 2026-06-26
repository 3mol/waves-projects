import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/orders/")({
  beforeLoad: () => {
    throw redirect({ to: "/orders/sales-orders" })
  },
})
