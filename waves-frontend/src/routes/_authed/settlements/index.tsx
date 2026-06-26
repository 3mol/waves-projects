import { createFileRoute } from "@tanstack/react-router"
import { ComingSoon } from "@/components/layout/coming-soon"

export const Route = createFileRoute("/_authed/settlements/")({
  component: () => <ComingSoon title="结算" />,
})
