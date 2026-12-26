import { SpuPublishWorkbench } from "@/features/goods/publish/spu-publish-workbench"
import { useActiveShops } from "@/lib/queries/use-base"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { z } from "zod"

const publishWorkbenchSearchSchema = z.object({
  shopCode: z.string().optional(),
})

export const Route = createFileRoute("/_authed/goods/spus/$code_/publish")({
  validateSearch: publishWorkbenchSearchSchema,
  component: SpuPublishWorkbenchPage,
})

function SpuPublishWorkbenchPage() {
  const { code } = Route.useParams()
  const search = Route.useSearch()
  const navigate = useNavigate()
  const { data: activeShops } = useActiveShops()

  const fallbackShop = activeShops?.[0]?.shopCode ?? "MEDUSA"
  const shopCode = search.shopCode?.trim() || fallbackShop

  return (
    <SpuPublishWorkbench
      spuCode={code}
      shopCode={shopCode}
      onShopChange={(nextShopCode) =>
        navigate({
          to: "/goods/spus/$code/publish",
          params: { code },
          search: { shopCode: nextShopCode },
        })
      }
    />
  )
}
