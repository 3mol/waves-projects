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
import { SalesOrderCreateDialog } from "@/features/orders/sales-order-create-dialog"
import { useActiveShops } from "@/lib/queries/use-base"
import { useSalesOrderList, useSalesOrderStats } from "@/lib/queries/use-order"
import { SalesOrderStatusLabels, SalesPlatformLabels } from "@/lib/schemas/common"
import type { SalesOrderResponse } from "@/lib/schemas/order"
import { formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/orders/sales-orders/")({
  component: SalesOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "待确认", statuses: ["PENDING"] },
  { label: "待履约", statuses: ["CONFIRMED"] },
  { label: "履约中", statuses: ["FULFILLING"] },
  { label: "已发货/完成", statuses: ["SHIPPED", "COMPLETED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function SalesOrderListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const [shopFilter, setShopFilter] = useState("")
  const [createOpen, setCreateOpen] = useState(false)

  const { data: activeShops } = useActiveShops()
  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = useSalesOrderList(
    activeStatuses,
    shopFilter || undefined,
  )
  const stats = useSalesOrderStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "🛒", label: "销售单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "⏳",
      label: "待确认 / 待履约",
      value: (byStatus.PENDING ?? 0) + (byStatus.CONFIRMED ?? 0),
      tone: "text-b2-accent",
    },
    {
      emoji: "📦",
      label: "履约中 / 已发货",
      value: (byStatus.FULFILLING ?? 0) + (byStatus.SHIPPED ?? 0),
      tone: "text-amber-600",
    },
    {
      emoji: "✅",
      label: "已完成 / 已取消",
      value: (byStatus.COMPLETED ?? 0) + (byStatus.CANCELLED ?? 0),
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="销售订单"
        actions={
          <PermissionGate permission="order:sales:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建销售订单
            </Button>
          </PermissionGate>
        }
      />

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

      <div className="flex flex-wrap items-center justify-between gap-3">
        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={activeFilter}
          onChange={handleFilterChange}
        />
        <select
          aria-label="按店铺筛选销售订单"
          className="h-9 rounded-md border bg-background px-3 text-sm"
          value={shopFilter}
          onChange={(e) => {
            setShopFilter(e.target.value)
            setPage(0)
          }}
        >
          <option value="">全部店铺</option>
          {(activeShops ?? []).map((s) => (
            <option key={s.shopCode} value={s.shopCode}>
              {s.shopCode} - {s.shopName}
            </option>
          ))}
        </select>
      </div>

      <B2Table<SalesOrderResponse>
        columns={[
          {
            key: "code",
            header: "销售单号",
            cell: (so) => <span className="font-mono text-xs">{so.salesOrderCode}</span>,
          },
          {
            key: "shopCode",
            header: "所属店铺",
            cell: (so) => <span className="font-mono text-xs">{so.shopCode}</span>,
          },
          {
            key: "platformOrderNo",
            header: "平台订单号",
            cell: (so) => <span className="font-mono text-xs">{so.platformOrderNo || "—"}</span>,
          },
          {
            key: "salesPlatform",
            header: "销售平台",
            cell: (so) => SalesPlatformLabels[so.salesPlatform],
          },
          {
            key: "totalAmount",
            header: "总金额",
            className: "text-right",
            cell: (so) => <span className="font-mono">{formatMoney(so.totalAmount)}</span>,
          },
          {
            key: "items",
            header: "明细数",
            className: "text-right",
            cell: (so) => <span className="font-mono">{so.items.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (so) => <B2Badge status={so.status} labels={SalesOrderStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(so) => so.salesOrderCode}
        onRowClick={(so) =>
          navigate({
            to: "/orders/sales-orders/$code",
            params: { code: so.salesOrderCode },
          })
        }
        emptyText="暂无销售订单"
      />

      <SalesOrderCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
