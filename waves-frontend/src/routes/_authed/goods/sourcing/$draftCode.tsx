import { SourcingDraftWorkbench } from "@/features/goods/sourcing/sourcing-draft-workbench"
import { createFileRoute } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/goods/sourcing/$draftCode")({
  component: SourcingDraftDetailRoute,
})

function SourcingDraftDetailRoute() {
  const { draftCode } = Route.useParams()
  return <SourcingDraftWorkbench draftCode={draftCode} />
}
