import { PermissionGate } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { LogisticsChannelDialog } from "@/features/logistics/logistics-channel-dialog"
import { useLogisticsChannelList } from "@/lib/queries/use-logistics"
import { ChannelTypeLabels } from "@/lib/schemas/common"
import type { LogisticsChannelResponse } from "@/lib/schemas/logistics"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/logistics/channels/")({
  component: LogisticsChannelListPage,
})

function LogisticsChannelListPage() {
  const { content, pagination, isLoading, error } = useLogisticsChannelList()
  const [createOpen, setCreateOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<LogisticsChannelResponse | null>(null)

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="物流渠道"
        actions={
          <PermissionGate permission="logistics:channel:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建渠道
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<LogisticsChannelResponse>
        columns={[
          {
            key: "code",
            header: "渠道编码",
            cell: (c) => <span className="font-mono text-xs">{c.code}</span>,
          },
          {
            key: "name",
            header: "渠道名称",
            cell: (c) => c.name,
          },
          {
            key: "carrier",
            header: "承运商",
            cell: (c) => c.carrier,
          },
          {
            key: "type",
            header: "类型",
            cell: (c) => ChannelTypeLabels[c.type] ?? c.type,
          },
          {
            key: "attrs",
            header: "支持属性",
            cell: (c) =>
              c.supportedLogisticsAttributes.length === 0 ? (
                <span className="text-muted-foreground">不限</span>
              ) : (
                <div className="flex flex-wrap gap-1">
                  {c.supportedLogisticsAttributes.map((a) => (
                    <Badge key={a} variant="outline" className="text-xs">
                      {a}
                    </Badge>
                  ))}
                </div>
              ),
          },
          {
            key: "enabled",
            header: "状态",
            cell: (c) => (
              <B2Badge
                status={c.enabled ? "ENABLED" : "DISABLED"}
                labels={{ ENABLED: "启用", DISABLED: "停用" }}
              />
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "",
            className: "text-right w-20",
            cell: (c) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  setEditTarget(c)
                }}
              >
                编辑
              </Button>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(c) => c.code}
        emptyText="暂无物流渠道"
      />

      <LogisticsChannelDialog open={createOpen} onOpenChange={setCreateOpen} />
      {editTarget && (
        <LogisticsChannelDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          initial={editTarget}
        />
      )}
    </div>
  )
}
