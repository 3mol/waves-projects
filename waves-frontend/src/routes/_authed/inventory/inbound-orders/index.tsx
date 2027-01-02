import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  B2Badge,
  B2PageHeader,
  type B2Pagination,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef, resolveSourceDocType } from "@/features/common/doc-ref"
import { InboundOrderCreateDialog } from "@/features/inventory/stock-order-create-dialog"
import { useInboundOrderList, useInboundOrderStats } from "@/lib/queries/use-inventory"
import { InboundOrderStatusLabels, InboundSourceTypeLabels } from "@/lib/schemas/common"
import type { InboundOrderResponse } from "@/lib/schemas/inventory"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/inventory/inbound-orders/")({
  component: InboundOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "进行中", statuses: ["PROCESSING"] },
  { label: "已确认", statuses: ["CONFIRMED"] },
]

function InboundOrderListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)
  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, total, pagination, setPage, isLoading, error } =
    useInboundOrderList(activeStatuses)
  const stats = useInboundOrderStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const kpis = [
    { emoji: "📥", label: "入库单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "⏳",
      label: "进行中",
      value: s?.byStatus?.PROCESSING ?? 0,
      tone: "text-b2-accent",
    },
    {
      emoji: "✅",
      label: "已确认",
      value: s?.byStatus?.CONFIRMED ?? 0,
      tone: "text-emerald-600",
    },
    {
      emoji: "✍️",
      label: "手工入库",
      value: s?.extra?.manual ?? 0,
      tone: "text-amber-600",
    },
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
      <B2PageHeader
        title="入库单"
        actions={
          <PermissionGate permission="inventory:inbound:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建入库单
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

      <FilterChips
        items={STATUS_FILTERS.map((f) => f.label)}
        active={activeFilter}
        onChange={handleFilterChange}
      />

      <B2Table<InboundOrderResponse>
        columns={[
          {
            key: "code",
            header: "入库单号",
            cell: (o) => <span className="font-mono text-xs">{o.inboundOrderCode}</span>,
          },
          {
            key: "warehouse",
            header: "仓库",
            cell: (o) => <span className="font-mono text-xs">{o.warehouseCode}</span>,
          },
          {
            key: "sourceType",
            header: "来源类型",
            cell: (o) => InboundSourceTypeLabels[o.sourceType] ?? o.sourceType,
          },
          {
            key: "sourceCode",
            header: "来源单号",
            cell: (o) => (
              <DocRef type={resolveSourceDocType(o.sourceType, o.sourceCode)} code={o.sourceCode} />
            ),
          },
          {
            key: "items",
            header: "明细数",
            className: "text-right",
            cell: (o) => <span className="font-mono">{o.items.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (o) => <B2Badge status={o.status} labels={InboundOrderStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        onRowClick={(row) =>
          navigate({
            to: "/inventory/inbound-orders/$code",
            params: { code: row.inboundOrderCode },
          })
        }
        rowKey={(o) => o.inboundOrderCode}
        emptyText="暂无入库单"
      />

      <InboundOrderCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
