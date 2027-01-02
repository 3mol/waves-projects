import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { ReceiveOrderDialog } from "@/features/purchase/receive-order-dialog"
import { useReceiveOrderList, useReceiveOrderStats } from "@/lib/queries/use-purchase"
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import type { ReceiveOrderResponse } from "@/lib/schemas/purchase"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/purchase/receive-orders/")({
  component: ReceiveOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "已确认", statuses: ["CONFIRMED"] },
]

function ReceiveOrderListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)

  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = useReceiveOrderList(activeStatuses)
  const stats = useReceiveOrderStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const kpis = [
    { emoji: "📦", label: "收货单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "📝",
      label: "草稿待确认",
      value: s?.byStatus?.DRAFT ?? 0,
      tone: "text-b2-accent",
    },
    {
      emoji: "✅",
      label: "已确认入库",
      value: s?.byStatus?.CONFIRMED ?? 0,
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="收货单"
        actions={
          <PermissionGate permission="purchase:receive:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建收货单
            </Button>
          </PermissionGate>
        }
      />

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        {kpis.map((k) => (
          <KpiCard
            key={k.label}
            emoji={k.emoji}
            label={k.label}
            value={k.value}
            tone={k.tone}
            loading={stats.isLoading}
          />
        ))}
      </div>

      <FilterChips
        items={STATUS_FILTERS.map((f) => f.label)}
        active={activeFilter}
        onChange={handleFilterChange}
      />

      <B2Table<ReceiveOrderResponse>
        columns={[
          {
            key: "code",
            header: "收货单号",
            cell: (ro) => <span className="font-mono text-xs">{ro.receiveOrderCode}</span>,
          },
          {
            key: "supplierCode",
            header: "供应商",
            cell: (ro) => <span className="font-mono text-xs">{ro.supplierCode}</span>,
          },
          {
            key: "warehouseCode",
            header: "收货仓库",
            cell: (ro) => <span className="font-mono text-xs">{ro.warehouseCode}</span>,
          },
          {
            key: "poCodes",
            header: "关联采购单",
            cell: (ro) => {
              const poCodes = Array.from(new Set(ro.items.map((it) => it.purchaseOrderCode)))
              if (poCodes.length === 0) return <span className="text-muted-foreground">—</span>
              return (
                <div className="flex flex-wrap gap-1.5">
                  {poCodes.map((poCode) => (
                    <DocRef key={poCode} type="purchase-order" code={poCode} />
                  ))}
                </div>
              )
            },
          },
          {
            key: "items",
            header: "明细数",
            className: "text-right",
            cell: (ro) => <span className="font-mono">{ro.items.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (ro) => <B2Badge status={ro.status} labels={ReceiveOrderStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(ro) => ro.receiveOrderCode}
        onRowClick={(ro) =>
          navigate({
            to: "/purchase/receive-orders/$code",
            params: { code: ro.receiveOrderCode },
          })
        }
        emptyText="暂无收货单"
      />

      <ReceiveOrderDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
