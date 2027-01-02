import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  B2Badge,
  B2PageHeader,
  type B2Pagination,
  B2Table,
  FilterChips,
  auditTimeColumn,
} from "@/features/common/b2"
import { WarehouseDialog } from "@/features/inventory/warehouse-dialog"
import { useWarehouseList } from "@/lib/queries/use-inventory"
import { WarehouseTypeLabels, WarehouseTypeSchema } from "@/lib/schemas/common"
import type { WarehouseResponse } from "@/lib/schemas/inventory"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/inventory/warehouses/")({
  component: WarehouseListPage,
})

const TYPE_FILTERS: { label: string; type?: string }[] = [
  { label: "全部" },
  ...WarehouseTypeSchema.options.map((t) => ({
    label: WarehouseTypeLabels[t] ?? t,
    type: t,
  })),
]

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function WarehouseListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const activeType = TYPE_FILTERS[activeFilter]?.type
  const { content, total, pagination, setPage, isLoading, error } = useWarehouseList(activeType)

  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<WarehouseResponse | null>(null)

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  function openCreate() {
    setEditTarget(null)
    setDialogOpen(true)
  }

  function openEdit(w: WarehouseResponse) {
    setEditTarget(w)
    setDialogOpen(true)
  }

  const b2Pagination: B2Pagination | undefined = pagination
    ? {
        page: pagination.page,
        size: pagination.size,
        total,
        onPageChange: pagination.onPageChange,
        onSizeChange: pagination.onSizeChange,
      }
    : undefined

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="仓库管理"
        actions={
          <PermissionGate permission="inventory:warehouse:write">
            <Button size="sm" className="rounded-lg" onClick={openCreate}>
              新建仓库
            </Button>
          </PermissionGate>
        }
      />

      <FilterChips
        items={TYPE_FILTERS.map((f) => f.label)}
        active={activeFilter}
        onChange={handleFilterChange}
      />

      <B2Table<WarehouseResponse>
        columns={[
          {
            key: "code",
            header: "仓库编码",
            cell: (w) => <span className="font-mono text-xs">{w.code}</span>,
          },
          {
            key: "name",
            header: "仓库名称",
            cell: (w) => <span className="font-medium">{w.name}</span>,
          },
          {
            key: "type",
            header: "类型",
            cell: (w) => WarehouseTypeLabels[w.type] ?? w.type,
          },
          {
            key: "address",
            header: "地址",
            cell: (w) => <span className="text-muted-foreground text-xs">{w.address || "—"}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (w) => (
              <B2Badge status={w.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "",
            className: "text-right w-24",
            cell: (w) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  openEdit(w)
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
        pagination={b2Pagination}
        rowKey={(w) => w.code}
        emptyText="暂无仓库"
      />

      <WarehouseDialog open={dialogOpen} onOpenChange={setDialogOpen} initial={editTarget} />
    </div>
  )
}
