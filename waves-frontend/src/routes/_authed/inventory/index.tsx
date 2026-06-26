import { createFileRoute } from "@tanstack/react-router"
import { ComingSoon } from "@/components/layout/coming-soon"

export const Route = createFileRoute("/_authed/inventory/")({
  component: () => <ComingSoon title="库存" />,
})
