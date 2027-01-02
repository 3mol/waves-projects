import {
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { useShipmentList, useShipmentStats } from "@/lib/queries/use-logistics"
import { ShipmentStatusLabels } from "@/lib/schemas/common"
import type { ShipmentResponse } from "@/lib/schemas/logistics"
import { formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/logistics/shipments/")({
  component: ShipmentListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "待揽收", statuses: ["CREATED", "LABEL_PRINTED"] },
  {
    label: "运输中",
    statuses: ["PICKED_UP", "IN_TRANSIT", "CUSTOMS_CLEARED", "OUT_FOR_DELIVERY"],
  },
  { label: "已签收", statuses: ["DELIVERED"] },
  { label: "已完成", statuses: ["COMPLETED"] },
  { label: "异常", statuses: ["EXCEPTION"] },
]

function ShipmentListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = useShipmentList(activeStatuses)
  const stats = useShipmentStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "🚚", label: "运单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "🏷️",
      label: "待揽收",
      value: (byStatus.CREATED ?? 0) + (byStatus.LABEL_PRINTED ?? 0),
      tone: "text-b2-accent",
    },
    {
      emoji: "🛫",
      label: "运输 / 派送中",
      value:
        (byStatus.PICKED_UP ?? 0) +
        (byStatus.IN_TRANSIT ?? 0) +
        (byStatus.CUSTOMS_CLEARED ?? 0) +
        (byStatus.OUT_FOR_DELIVERY ?? 0) +
        (byStatus.DELIVERED ?? 0),
      tone: "text-amber-600",
    },
    {
      emoji: "⚠️",
      label: "异常运单",
      value: byStatus.EXCEPTION ?? 0,
      tone: "text-red-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader title="运单" />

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

      <B2Table<ShipmentResponse>
        columns={[
          {
            key: "shipmentCode",
            header: "运单号",
            cell: (sh) => <span className="font-mono text-xs">{sh.shipmentCode}</span>,
          },
          {
            key: "trackingNo",
            header: "跟踪号",
            cell: (sh) => <span className="font-mono text-xs">{sh.trackingNo || "—"}</span>,
          },
          {
            key: "packageCode",
            header: "包裹号",
            cell: (sh) => <DocRef type="package" code={sh.packageCode} />,
          },
          {
            key: "channelCode",
            header: "渠道",
            cell: (sh) => <span className="font-mono text-xs">{sh.channelCode}</span>,
          },
          {
            key: "destinationCountry",
            header: "目的国",
            cell: (sh) => sh.destinationCountry || "—",
          },
          {
            key: "weight",
            header: "重量",
            className: "text-right",
            cell: (sh) => (
              <span className="font-mono">
                {sh.weight != null ? `${Number(sh.weight).toFixed(2)} kg` : "—"}
              </span>
            ),
          },
          {
            key: "freight",
            header: "运费",
            className: "text-right",
            cell: (sh) => (
              <span className="font-mono">
                {sh.freight != null && sh.currencyCode && sh.currencyCode !== "CNY"
                  ? `${sh.currencyCode} `
                  : ""}
                {formatMoney(sh.freight)}
              </span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (sh) => <B2Badge status={sh.status} labels={ShipmentStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(sh) => sh.shipmentCode}
        onRowClick={(sh) =>
          navigate({
            to: "/logistics/shipments/$code",
            params: { code: sh.shipmentCode },
          })
        }
        emptyText="暂无运单"
      />
    </div>
  )
}
