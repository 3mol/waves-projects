import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/transfers/")({
  beforeLoad: () => {
    throw redirect({ to: "/transfers/transfer-orders" })
  },
})
