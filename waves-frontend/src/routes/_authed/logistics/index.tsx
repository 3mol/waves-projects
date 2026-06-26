import { createFileRoute } from "@tanstack/react-router"
import { ComingSoon } from "@/components/layout/coming-soon"

export const Route = createFileRoute("/_authed/logistics/")({
  component: () => <ComingSoon title="物流" />,
})
