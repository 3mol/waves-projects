import {
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import {
  useMultiPackageShipmentList,
  useMultiPackageShipmentStats,
} from "@/lib/queries/use-logistics"
import { ShipmentStatusLabels } from "@/lib/schemas/common"
import type { MultiPackageShipmentResponse } from "@/lib/schemas/logistics"
import { formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/logistics/multi-package-shipments/")({
  component: MultiPackageShipmentListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "待发运", statuses: ["CREATED"] },
  { label: "运输中", statuses: ["IN_TRANSIT"] },
  { label: "已完成", statuses: ["COMPLETED"] },
]

function MultiPackageShipmentListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } =
    useMultiPackageShipmentList(activeStatuses)
  const stats = useMultiPackageShipmentStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "📦", label: "多包裹货件总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "⏳",
      label: "待发运",
      value: byStatus.CREATED ?? 0,
      tone: "text-b2-accent",
    },
    {
      emoji: "🚢",
      label: "运输中",
      value: byStatus.IN_TRANSIT ?? 0,
      tone: "text-amber-600",
    },
    {
      emoji: "✅",
      label: "已完成",
      value: byStatus.COMPLETED ?? 0,
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader title="多包裹货件" />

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

      <B2Table<MultiPackageShipmentResponse>
        columns={[
          {
            key: "shipmentCode",
            header: "货件号",
            cell: (m) => <span className="font-mono text-xs">{m.shipmentCode}</span>,
          },
          {
            key: "trackingNo",
            header: "跟踪号",
            cell: (m) => <span className="font-mono text-xs">{m.trackingNo || "—"}</span>,
          },
          {
            key: "channelCode",
            header: "物流渠道",
            cell: (m) => <span className="font-mono text-xs">{m.channelCode}</span>,
          },
          {
            key: "destinationWarehouseCode",
            header: "目的仓库",
            cell: (m) => <span className="font-mono text-xs">{m.destinationWarehouseCode}</span>,
          },
          {
            key: "boxes",
            header: "箱数",
            className: "text-right",
            cell: (m) => <span className="font-mono">{m.boxes.length}</span>,
          },
          {
            key: "weight",
            header: "重量",
            className: "text-right",
            cell: (m) => (
              <span className="font-mono">
                {m.weight != null ? `${Number(m.weight).toFixed(2)} kg` : "—"}
              </span>
            ),
          },
          {
            key: "freight",
            header: "运费",
            className: "text-right",
            cell: (m) => (
              <span className="font-mono">
                {m.freight != null && m.currencyCode && m.currencyCode !== "CNY"
                  ? `${m.currencyCode} `
                  : ""}
                {formatMoney(m.freight)}
              </span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (m) => <B2Badge status={m.status} labels={ShipmentStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(m) => m.shipmentCode}
        onRowClick={(m) =>
          navigate({
            to: "/logistics/multi-package-shipments/$code",
            params: { code: m.shipmentCode },
          })
        }
        emptyText="暂无多包裹货件"
      />
    </div>
  )
}
