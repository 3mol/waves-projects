import {
  B2Badge,
  type B2Pagination,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { FulfillmentCreateDialog } from "@/features/transfers/fulfillment-create-dialog"
import { useTransferFulfillmentList, useTransferFulfillmentStats } from "@/lib/queries/use-transfer"
import { TransferFulfillmentStatusLabels } from "@/lib/schemas/common"
import type { FulfillmentResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/transfers/fulfillments/")({
  component: FulfillmentListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "待下发", statuses: ["PENDING"] },
  { label: "仓库处理中", statuses: ["WAREHOUSE_PROCESSING"] },
  { label: "待运输", statuses: ["WAIT_TRANSPORT"] },
  {
    label: "运输中",
    statuses: ["DISPATCHING", "IN_TRANSIT"],
  },
  { label: "已完成", statuses: ["COMPLETED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function FulfillmentListPage() {
  const [createOpen, setCreateOpen] = useState(false)
  const [activeFilter, setActiveFilter] = useState(0)
  const activeStatuses = STATUS_FILTERS[activeFilter].statuses
  const { content, total, pagination, isLoading, error } =
    useTransferFulfillmentList(activeStatuses)
  const stats = useTransferFulfillmentStats()
  const navigate = useNavigate()

  const s = stats.data
  const inTransit = (s?.byStatus?.DISPATCHING ?? 0) + (s?.byStatus?.IN_TRANSIT ?? 0)
  const packing = (s?.byStatus?.WAREHOUSE_PROCESSING ?? 0) + (s?.byStatus?.WAIT_TRANSPORT ?? 0)
  const kpis = [
    { emoji: "📋", label: "履约总数", value: s?.total ?? 0, tone: "" },
    { emoji: "📦", label: "仓内作业", value: packing, tone: "text-amber-600" },
    { emoji: "🚚", label: "运输中", value: inTransit, tone: "text-b2-accent" },
    { emoji: "✅", label: "已完成", value: s?.byStatus?.COMPLETED ?? 0, tone: "text-emerald-600" },
  ]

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
      <div className="flex items-end justify-between gap-4 pb-1">
        <h1 className="text-2xl font-bold tracking-tight">调拨履约</h1>
      </div>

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
        onChange={setActiveFilter}
      />

      <B2Table<FulfillmentResponse>
        columns={[
          {
            key: "code",
            header: "履约单号",
            cell: (f) => <span className="font-mono text-xs">{f.fulfillmentCode}</span>,
          },
          {
            key: "dest",
            header: "目的仓",
            cell: (f) => <span className="font-mono text-xs">{f.toWarehouseCode}</span>,
          },
          {
            key: "members",
            header: "成员调拨单",
            cell: (f) => (
              <div className="flex flex-wrap gap-x-2">
                {f.memberOrderCodes.length === 0 ? (
                  <span className="text-muted-foreground">—</span>
                ) : (
                  f.memberOrderCodes.map((c) => <DocRef key={c} type="transfer-order" code={c} />)
                )}
              </div>
            ),
          },
          {
            key: "boxes",
            header: "箱数",
            className: "text-right",
            cell: (f) => <span className="font-mono">{f.boxes.length}</span>,
          },
          {
            key: "channel",
            header: "物流渠道",
            cell: (f) => <span className="font-mono text-xs">{f.channelCode || "—"}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (f) => <B2Badge status={f.status} labels={TransferFulfillmentStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        rowKey={(f) => f.fulfillmentCode}
        onRowClick={(row) =>
          navigate({
            to: "/transfers/fulfillments/$code",
            params: { code: row.fulfillmentCode },
          })
        }
        emptyText="暂无履约单"
      />

      <FulfillmentCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
