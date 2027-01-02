import {
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { usePackageList, usePackageStats } from "@/lib/queries/use-order"
import { PackageStatusLabels } from "@/lib/schemas/common"
import type { PackageResponse } from "@/lib/schemas/order"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/orders/packages/")({
  component: PackageListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "已创建", statuses: ["CREATED"] },
  { label: "已打包", statuses: ["PACKED"] },
  { label: "已交接", statuses: ["HANDED_OVER"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function PackageListPage() {
  const [activeFilter, setActiveFilter] = useState(0)

  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = usePackageList(activeStatuses)
  const stats = usePackageStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "📦", label: "包裹总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "🆕",
      label: "已创建",
      value: byStatus.CREATED ?? 0,
      tone: "text-b2-accent",
    },
    {
      emoji: "🎁",
      label: "已打包",
      value: byStatus.PACKED ?? 0,
      tone: "text-amber-600",
    },
    {
      emoji: "🚚",
      label: "已交接 / 已取消",
      value: (byStatus.HANDED_OVER ?? 0) + (byStatus.CANCELLED ?? 0),
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader title="包裹" />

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

      <B2Table<PackageResponse>
        columns={[
          {
            key: "packageCode",
            header: "包裹号",
            cell: (p) => <span className="font-mono text-xs">{p.packageCode}</span>,
          },
          {
            key: "fulfillmentOrderCode",
            header: "履约单号",
            cell: (p) => <DocRef type="fulfillment-order" code={p.fulfillmentOrderCode} />,
          },
          {
            key: "shipmentCode",
            header: "运单号",
            cell: (p) => <DocRef type="shipment" code={p.shipmentCode} />,
          },
          {
            key: "weight",
            header: "重量",
            className: "text-right",
            cell: (p) => (
              <span className="font-mono">
                {p.weight != null ? `${Number(p.weight).toFixed(2)} kg` : "—"}
              </span>
            ),
          },
          {
            key: "items",
            header: "SKU 数",
            className: "text-right",
            cell: (p) => <span className="font-mono">{p.items.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (p) => <B2Badge status={p.status} labels={PackageStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(p) => p.packageCode}
        onRowClick={(p) =>
          navigate({
            to: "/orders/packages/$code",
            params: { code: p.packageCode },
          })
        }
        emptyText="暂无包裹"
      />
    </div>
  )
}
