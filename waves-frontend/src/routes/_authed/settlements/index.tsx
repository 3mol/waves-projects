import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/settlements/")({
  beforeLoad: () => {
    throw redirect({ to: "/settlements/settlement-orders" })
  },
})
