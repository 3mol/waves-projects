import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { SupplierDialog } from "@/features/purchase/supplier-dialog"
import { useSupplierList } from "@/lib/queries/use-purchase"
import type { SupplierResponse } from "@/lib/schemas/purchase"
import { createFileRoute } from "@tanstack/react-router"
import { ExternalLinkIcon } from "lucide-react"
import { useState } from "react"

export const Route = createFileRoute("/_authed/purchase/suppliers/")({
  component: SupplierListPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function SupplierListPage() {
  const { content, pagination, isLoading, error } = useSupplierList()
  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<SupplierResponse | null>(null)

  function openCreate() {
    setEditTarget(null)
    setDialogOpen(true)
  }

  function openEdit(s: SupplierResponse) {
    setEditTarget(s)
    setDialogOpen(true)
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="供应商"
        actions={
          <PermissionGate permission="purchase:supplier:write">
            <Button size="sm" className="rounded-lg" onClick={openCreate}>
              新建供应商
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<SupplierResponse>
        columns={[
          {
            key: "code",
            header: "供应商编码",
            cell: (s) => <span className="font-mono text-xs">{s.code}</span>,
          },
          {
            key: "name",
            header: "名称",
            cell: (s) => (
              <div className="flex items-center gap-2">
                <span className="font-medium">{s.name}</span>
                {s.sourcePlatform && (
                  <span className="bg-muted text-muted-foreground rounded px-1.5 py-0.5 text-[10px] font-medium uppercase">
                    {s.sourcePlatform}
                  </span>
                )}
                {s.shopUrl && (
                  <a
                    href={s.shopUrl}
                    target="_blank"
                    rel="noreferrer"
                    onClick={(e) => e.stopPropagation()}
                    className="text-primary hover:opacity-80"
                    title="打开供应商店铺"
                  >
                    <ExternalLinkIcon className="size-3.5" />
                  </a>
                )}
              </div>
            ),
          },
          {
            key: "contactName",
            header: "联系人",
            cell: (s) => s.contactName || "—",
          },
          {
            key: "contactPhone",
            header: "电话",
            cell: (s) => <span className="font-mono text-xs">{s.contactPhone || "—"}</span>,
          },
          {
            key: "address",
            header: "地址",
            cell: (s) => <span className="text-muted-foreground text-xs">{s.address || "—"}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (s) => (
              <B2Badge status={s.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "",
            className: "text-right w-20",
            cell: (s) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  openEdit(s)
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
        rowKey={(s) => s.code}
        emptyText="暂无供应商"
      />

      <SupplierDialog open={dialogOpen} onOpenChange={setDialogOpen} initial={editTarget} />
    </div>
  )
}
