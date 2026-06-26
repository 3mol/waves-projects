import { createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/logistics/")({
  beforeLoad: () => {
    throw redirect({ to: "/logistics/shipments" })
  },
})
