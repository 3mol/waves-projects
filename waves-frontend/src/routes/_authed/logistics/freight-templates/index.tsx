import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { FreightCalculateDialog } from "@/features/logistics/freight-calculate-dialog"
import { FreightTemplateDialog } from "@/features/logistics/freight-template-dialog"
import { useFreightTemplateList } from "@/lib/queries/use-logistics"
import type { FreightTemplateResponse } from "@/lib/schemas/logistics"
import { formatMoney } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/logistics/freight-templates/")({
  component: FreightTemplateListPage,
})

function FreightTemplateListPage() {
  const { content, pagination, isLoading, error } = useFreightTemplateList()
  const [createOpen, setCreateOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<FreightTemplateResponse | null>(null)
  const [calcTarget, setCalcTarget] = useState<{
    channelCode: string
    destinationZone: string
  } | null>(null)

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="运费模板"
        actions={
          <>
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              onClick={() => setCalcTarget({ channelCode: "", destinationZone: "" })}
            >
              运费试算
            </Button>
            <PermissionGate permission="logistics:freight:write">
              <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
                新建模板
              </Button>
            </PermissionGate>
          </>
        }
      />

      <B2Table<FreightTemplateResponse>
        columns={[
          {
            key: "code",
            header: "模板编码",
            cell: (t) => <span className="font-mono text-xs">{t.code}</span>,
          },
          {
            key: "channelCode",
            header: "渠道",
            cell: (t) => <span className="font-mono text-xs">{t.channelCode}</span>,
          },
          {
            key: "destinationZone",
            header: "目的区域",
            cell: (t) => t.destinationZone || "—",
          },
          {
            key: "firstWeight",
            header: "首重",
            className: "text-right",
            cell: (t) => <span className="font-mono">{Number(t.firstWeight).toFixed(2)} kg</span>,
          },
          {
            key: "firstWeightPrice",
            header: "首重运费",
            className: "text-right",
            cell: (t) => <span className="font-mono">{formatMoney(t.firstWeightPrice)}</span>,
          },
          {
            key: "additionalWeight",
            header: "续重单位",
            className: "text-right",
            cell: (t) => (
              <span className="font-mono">{Number(t.additionalWeight).toFixed(2)} kg</span>
            ),
          },
          {
            key: "additionalWeightPrice",
            header: "续重运费",
            className: "text-right",
            cell: (t) => <span className="font-mono">{formatMoney(t.additionalWeightPrice)}</span>,
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "",
            className: "text-right w-32",
            cell: (t) => (
              <div className="flex justify-end gap-1">
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    setCalcTarget({
                      channelCode: t.channelCode,
                      destinationZone: t.destinationZone,
                    })
                  }}
                >
                  试算
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    setEditTarget(t)
                  }}
                >
                  编辑
                </Button>
              </div>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(t) => t.code}
        emptyText="暂无运费模板"
      />

      <FreightTemplateDialog open={createOpen} onOpenChange={setCreateOpen} />
      {editTarget && (
        <FreightTemplateDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          initial={editTarget}
        />
      )}
      {calcTarget && (
        <FreightCalculateDialog
          open
          onOpenChange={(o) => !o && setCalcTarget(null)}
          defaultChannelCode={calcTarget.channelCode}
          defaultDestinationZone={calcTarget.destinationZone}
        />
      )}
    </div>
  )
}
