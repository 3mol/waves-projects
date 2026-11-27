import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { GoodsCreateDialog } from "@/features/goods/goods-dialog"
import { useGoodsList } from "@/lib/queries/use-goods"
import { SalesPlatformLabels, SalesStatusLabels } from "@/lib/schemas/common"
import type { GoodsResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/goods/")({
  component: GoodsListPage,
})

function GoodsListPage() {
  const { content, pagination, isLoading, error } = useGoodsList()
  const navigate = useNavigate()
  const [createOpen, setCreateOpen] = useState(false)

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="平台商品"
        actions={
          <PermissionGate permission="goods:item:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建商品
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<GoodsResponse>
        columns={[
          {
            key: "platformSku",
            header: "平台 SKU",
            cell: (g) => <span className="font-mono text-xs">{g.platformSku}</span>,
          },
          {
            key: "name",
            header: "商品名称",
            cell: (g) => <span className="font-medium">{g.name}</span>,
          },
          {
            key: "salesPlatform",
            header: "销售平台",
            cell: (g) => SalesPlatformLabels[g.salesPlatform] ?? g.salesPlatform,
          },
          {
            key: "salesStatus",
            header: "销售状态",
            cell: (g) => <B2Badge status={g.salesStatus} labels={SalesStatusLabels} />,
          },
          {
            key: "relatedSku",
            header: "关联 SKU",
            cell: (g) =>
              g.relatedSkuCode ? (
                <div className="flex items-center gap-1.5">
                  <DocRef type="sku" code={g.relatedSkuCode} />
                  {g.relatedSkuName && (
                    <span className="text-muted-foreground max-w-44 truncate text-xs">
                      {g.relatedSkuName}
                    </span>
                  )}
                </div>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            key: "createdAt",
            header: "创建时间",
            cell: (g) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(g.createdAt)}</span>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(g) => String(g.id ?? g.platformSku)}
        onRowClick={(g) => {
          if (g.id != null) {
            navigate({ to: "/goods/$id", params: { id: String(g.id) } })
          }
        }}
        emptyText="暂无平台商品"
      />

      <GoodsCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
