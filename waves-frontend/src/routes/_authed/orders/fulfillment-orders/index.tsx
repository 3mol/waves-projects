import {
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { useFulfillmentOrderList, useFulfillmentOrderStats } from "@/lib/queries/use-order"
import { FulfillmentStatusLabels } from "@/lib/schemas/common"
import type { FulfillmentOrderResponse } from "@/lib/schemas/order"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/orders/fulfillment-orders/")({
  component: FulfillmentOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "待处理", statuses: ["PENDING"] },
  { label: "拣货中", statuses: ["PICKING"] },
  { label: "已打包", statuses: ["PACKED"] },
  { label: "已发货", statuses: ["SHIPPED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function FulfillmentOrderListPage() {
  const [activeFilter, setActiveFilter] = useState(0)

  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = useFulfillmentOrderList(activeStatuses)
  const stats = useFulfillmentOrderStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "📋", label: "履约单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "⏳",
      label: "待处理 / 拣货中",
      value: (byStatus.PENDING ?? 0) + (byStatus.PICKING ?? 0),
      tone: "text-b2-accent",
    },
    {
      emoji: "📦",
      label: "已打包",
      value: byStatus.PACKED ?? 0,
      tone: "text-amber-600",
    },
    {
      emoji: "🚚",
      label: "已发货 / 已取消",
      value: (byStatus.SHIPPED ?? 0) + (byStatus.CANCELLED ?? 0),
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader title="履约订单" />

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

      <B2Table<FulfillmentOrderResponse>
        columns={[
          {
            key: "code",
            header: "履约单号",
            cell: (f) => <span className="font-mono text-xs">{f.fulfillmentOrderCode}</span>,
          },
          {
            key: "salesOrderCode",
            header: "销售单号",
            cell: (f) => <DocRef type="sales-order" code={f.salesOrderCode} />,
          },
          {
            key: "warehouseCode",
            header: "仓库",
            cell: (f) => <span className="font-mono text-xs">{f.warehouseCode}</span>,
          },
          {
            key: "outboundOrderCode",
            header: "出库单号",
            cell: (f) => <DocRef type="outbound-order" code={f.outboundOrderCode} />,
          },
          {
            key: "items",
            header: "SKU 数",
            className: "text-right",
            cell: (f) => <span className="font-mono">{f.items.length}</span>,
          },
          {
            key: "packages",
            header: "包裹数",
            className: "text-right",
            cell: (f) => <span className="font-mono">{f.packages.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (f) => <B2Badge status={f.status} labels={FulfillmentStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(f) => f.fulfillmentOrderCode}
        onRowClick={(f) =>
          navigate({
            to: "/orders/fulfillment-orders/$code",
            params: { code: f.fulfillmentOrderCode },
          })
        }
        emptyText="暂无履约订单"
      />
    </div>
  )
}
