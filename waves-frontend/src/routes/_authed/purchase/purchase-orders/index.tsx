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
import { PurchaseAnalysisPanel } from "@/features/purchase/purchase-analysis-panel"
import { PurchaseOrderDialog } from "@/features/purchase/purchase-order-dialog"
import { usePurchaseOrderList, usePurchaseOrderStats } from "@/lib/queries/use-purchase"
import { PurchaseOrderStatusLabels } from "@/lib/schemas/common"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"
import { cn, formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/purchase/purchase-orders/")({
  component: PurchaseOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "待确认", statuses: ["SUBMITTED"] },
  { label: "待发运", statuses: ["CONFIRMED"] },
  { label: "发运/收货中", statuses: ["SHIPPED", "PARTIAL_RECEIVED"] },
  { label: "已完成", statuses: ["FULLY_RECEIVED", "CLOSED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function PurchaseOrderListPage() {
  const [view, setView] = useState<"list" | "analysis">("list")
  const [activeFilter, setActiveFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<PurchaseOrderResponse | null>(null)

  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = usePurchaseOrderList(activeStatuses)
  const stats = usePurchaseOrderStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "🧾", label: "采购单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "📝",
      label: "草稿 / 待确认",
      value: (byStatus.DRAFT ?? 0) + (byStatus.SUBMITTED ?? 0),
      tone: "text-b2-accent",
    },
    {
      emoji: "🚚",
      label: "待发运 / 收货中",
      value: (byStatus.CONFIRMED ?? 0) + (byStatus.SHIPPED ?? 0) + (byStatus.PARTIAL_RECEIVED ?? 0),
      tone: "text-amber-600",
    },
    {
      emoji: "✅",
      label: "已完成 / 已取消",
      value: (byStatus.FULLY_RECEIVED ?? 0) + (byStatus.CLOSED ?? 0) + (byStatus.CANCELLED ?? 0),
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="采购单"
        actions={
          <PermissionGate permission="purchase:order:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建采购单
            </Button>
          </PermissionGate>
        }
      />

      <div className="inline-flex rounded-lg border bg-muted/40 p-0.5 text-sm">
        <button
          type="button"
          onClick={() => setView("list")}
          className={cn(
            "rounded-md px-3.5 py-1.5 font-medium transition-colors",
            view === "list"
              ? "bg-background text-foreground shadow-xs"
              : "text-muted-foreground hover:text-foreground",
          )}
        >
          采购单列表
        </button>
        <button
          type="button"
          onClick={() => setView("analysis")}
          className={cn(
            "rounded-md px-3.5 py-1.5 font-medium transition-colors",
            view === "analysis"
              ? "bg-background text-foreground shadow-xs"
              : "text-muted-foreground hover:text-foreground",
          )}
        >
          成本分析
        </button>
      </div>

      {view === "list" ? (
        <>
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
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

          <B2Table<PurchaseOrderResponse>
            columns={[
              {
                key: "code",
                header: "采购单号",
                cell: (po) => <span className="font-mono text-xs">{po.purchaseOrderCode}</span>,
              },
              {
                key: "supplierCode",
                header: "供应商",
                cell: (po) => <span className="font-mono text-xs">{po.supplierCode}</span>,
              },
              {
                key: "totalAmount",
                header: "总金额",
                className: "text-right",
                cell: (po) => <span className="font-mono">{formatMoney(po.totalAmount)}</span>,
              },
              {
                key: "items",
                header: "明细数",
                className: "text-right",
                cell: (po) => <span className="font-mono">{po.items.length}</span>,
              },
              {
                key: "status",
                header: "状态",
                cell: (po) => <B2Badge status={po.status} labels={PurchaseOrderStatusLabels} />,
              },
              auditTimeColumn(),
              {
                key: "actions",
                header: "",
                className: "text-right w-20",
                cell: (po) =>
                  po.status === "DRAFT" ? (
                    <Button
                      variant="ghost"
                      size="sm"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={(e) => {
                        e.stopPropagation()
                        setEditTarget(po)
                      }}
                    >
                      编辑
                    </Button>
                  ) : null,
              },
            ]}
            data={content ?? []}
            loading={isLoading}
            error={error as Error | null}
            pagination={pagination}
            rowKey={(po) => po.purchaseOrderCode}
            onRowClick={(po) =>
              navigate({
                to: "/purchase/purchase-orders/$code",
                params: { code: po.purchaseOrderCode },
              })
            }
            emptyText="暂无采购单"
          />
        </>
      ) : (
        <PurchaseAnalysisPanel />
      )}

      <PurchaseOrderDialog open={createOpen} onOpenChange={setCreateOpen} />
      {editTarget && (
        <PurchaseOrderDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          initial={editTarget}
        />
      )}
    </div>
  )
}
