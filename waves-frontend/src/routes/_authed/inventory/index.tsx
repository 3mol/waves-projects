import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2PageHeader, type B2Pagination, B2Table, auditTimeColumn } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { InventoryOpDialog, type InventoryOpMode } from "@/features/inventory/inventory-op-dialog"
import { useInventoryList } from "@/lib/queries/use-inventory"
import type { InventoryResponse } from "@/lib/schemas/inventory"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/inventory/")({
  component: InventoryListPage,
})

function InventoryListPage() {
  const { content, total, pagination, isLoading, error } = useInventoryList()
  const [opOpen, setOpOpen] = useState(false)
  const [opMode, setOpMode] = useState<InventoryOpMode>("adjustment")
  const [opPreset, setOpPreset] = useState<{ warehouseCode: string; skuCode: string } | null>(null)

  function openOp(mode: InventoryOpMode, row?: InventoryResponse) {
    setOpMode(mode)
    setOpPreset(row ? { warehouseCode: row.warehouseCode, skuCode: row.skuCode } : null)
    setOpOpen(true)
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
        title="库存查询"
        actions={
          <PermissionGate permission="inventory:stock:adjust">
            <>
              <Button
                variant="outline"
                size="sm"
                className="rounded-lg"
                onClick={() => openOp("quality-hold")}
              >
                质检冻结
              </Button>
              <Button
                variant="outline"
                size="sm"
                className="rounded-lg"
                onClick={() => openOp("quality-release")}
              >
                质检释放
              </Button>
              <Button size="sm" className="rounded-lg" onClick={() => openOp("adjustment")}>
                库存调整
              </Button>
            </>
          </PermissionGate>
        }
      />

      <B2Table<InventoryResponse>
        columns={[
          {
            key: "warehouseCode",
            header: "仓库编码",
            cell: (r) => <span className="font-mono text-xs">{r.warehouseCode}</span>,
          },
          {
            key: "skuCode",
            header: "SKU 编码",
            cell: (r) => <DocRef type="sku" code={r.skuCode} />,
          },
          {
            key: "availableQty",
            header: "可用",
            className: "text-right",
            cell: (r) => <span className="font-mono">{r.availableQty}</span>,
          },
          {
            key: "lockedQty",
            header: "锁定",
            className: "text-right",
            cell: (r) => <span className="font-mono text-amber-600">{r.lockedQty}</span>,
          },
          {
            key: "inTransitQty",
            header: "在途",
            className: "text-right",
            cell: (r) => <span className="font-mono text-blue-600">{r.inTransitQty}</span>,
          },
          {
            key: "unavailableQty",
            header: "不可用",
            className: "text-right",
            cell: (r) => (
              <span className="text-muted-foreground font-mono">{r.unavailableQty}</span>
            ),
          },
          {
            key: "totalQty",
            header: "总量",
            className: "text-right",
            cell: (r) => <span className="font-mono font-medium">{r.totalQty}</span>,
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "",
            className: "text-right w-40",
            cell: (r) => (
              <div className="flex justify-end gap-1">
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    openOp("quality-hold", r)
                  }}
                >
                  冻结
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    openOp("quality-release", r)
                  }}
                >
                  释放
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    openOp("adjustment", r)
                  }}
                >
                  调整
                </Button>
              </div>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        rowKey={(r) => `${r.warehouseCode}:${r.skuCode}`}
        emptyText="暂无库存记录"
      />

      <InventoryOpDialog open={opOpen} onOpenChange={setOpOpen} mode={opMode} preset={opPreset} />
    </div>
  )
}
