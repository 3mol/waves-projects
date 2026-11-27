import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table } from "@/features/common/b2"
import { AttributeDefDialog } from "@/features/goods/attribute-def-dialog"
import { useAttributeDefList } from "@/lib/queries/use-goods"
import { AttributeValueTypeLabels } from "@/lib/schemas/common"
import type { AttributeDefResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/goods/attribute-defs/")({
  component: AttributeDefListPage,
})

function AttributeDefListPage() {
  const { content, pagination, isLoading, error } = useAttributeDefList()
  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<AttributeDefResponse | null>(null)

  function openCreate() {
    setEditTarget(null)
    setDialogOpen(true)
  }

  function openEdit(def: AttributeDefResponse) {
    setEditTarget(def)
    setDialogOpen(true)
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="属性定义"
        actions={
          <PermissionGate permission="goods:attr:write">
            <Button size="sm" className="rounded-lg" onClick={openCreate}>
              新建属性
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<AttributeDefResponse>
        columns={[
          {
            key: "code",
            header: "属性编码",
            cell: (d) => <span className="font-mono text-xs">{d.code}</span>,
          },
          {
            key: "name",
            header: "名称",
            cell: (d) => <span className="font-medium">{d.name}</span>,
          },
          {
            key: "valueType",
            header: "值类型",
            cell: (d) => <B2Badge status={d.valueType} labels={AttributeValueTypeLabels} />,
          },
          {
            key: "unit",
            header: "单位",
            cell: (d) => d.unit || "—",
          },
          {
            key: "options",
            header: "枚举选项",
            cell: (d) =>
              d.options.length === 0 ? (
                <span className="text-muted-foreground">—</span>
              ) : (
                <div className="flex flex-wrap gap-1">
                  {d.options.map((o) => (
                    <span key={o} className="bg-muted/60 rounded-md border px-1.5 py-0.5 text-xs">
                      {o}
                    </span>
                  ))}
                </div>
              ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (d) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(d.updatedAt)}</span>
            ),
          },
          {
            key: "actions",
            header: "",
            className: "text-right w-20",
            cell: (d) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  openEdit(d)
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
        rowKey={(d) => d.code}
        emptyText="暂无属性定义"
      />

      <AttributeDefDialog open={dialogOpen} onOpenChange={setDialogOpen} initial={editTarget} />
    </div>
  )
}
