import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent } from "@/components/ui/card"
import { DocRef } from "@/features/common/doc-ref"
import { TransferOrderCreateDialog } from "@/features/transfers/transfer-order-create-dialog"
import { useTransferOrderList, useTransferOrderStats } from "@/lib/queries/use-transfer"
import { TransferStatusLabels } from "@/lib/schemas/common"
import type { TransferOrderResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/")({
  component: TransferOrderListPage,
})

/** 状态分组 → 筛选 chip（B2 设计：全部/草稿/已确认/运输中/已完成）。 */
const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "已确认", statuses: ["CONFIRMED"] },
  {
    label: "运输中",
    statuses: ["WAREHOUSE_PROCESSING", "WAIT_TRANSPORT", "DISPATCHING", "IN_TRANSIT"],
  },
  { label: "已完成", statuses: ["COMPLETED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

const columns: ColumnDef<TransferOrderResponse>[] = [
  {
    accessorKey: "transferOrderCode",
    header: "调拨单号",
    cell: ({ row }) => <span className="font-mono">{row.original.transferOrderCode}</span>,
  },
  {
    accessorKey: "fromWarehouseCode",
    header: "路线",
    cell: ({ row }) => (
      <span className="text-muted-foreground font-mono text-xs">
        <span className="text-foreground font-medium">{row.original.fromWarehouseCode}</span>
        {" → "}
        <span className="text-foreground font-medium">{row.original.toWarehouseCode}</span>
      </span>
    ),
  },
  {
    accessorKey: "transferPlanCode",
    header: "关联计划",
    cell: ({ row }) => <DocRef type="transfer-plan" code={row.original.transferPlanCode} />,
  },
  {
    accessorKey: "fulfillmentCode",
    header: "履约",
    cell: ({ row }) => <DocRef type="transfer-fulfillment" code={row.original.fulfillmentCode} />,
  },
  {
    accessorKey: "items",
    header: "SKU",
    cell: ({ row }) => <span className="font-mono">{row.original.items.length}</span>,
  },
  {
    accessorKey: "boxes",
    header: "箱",
    cell: ({ row }) => <span className="font-mono">{row.original.boxes.length}</span>,
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => <StatusBadge value={row.original.status} labelMap={TransferStatusLabels} />,
  },
]

function TransferOrderListPage() {
  const { content, total, pagination, isLoading, error } = useTransferOrderList()
  const stats = useTransferOrderStats()
  const navigate = useNavigate()
  const [createOpen, setCreateOpen] = useState(false)
  const [activeFilter, setActiveFilter] = useState(0)

  // KPI 卡（B2 设计：total / 草稿 / 在途 / 待组履约；emoji 仅此处，低调锚点）
  const s = stats.data
  const inTransit = (s?.byStatus?.DISPATCHING ?? 0) + (s?.byStatus?.IN_TRANSIT ?? 0)
  const kpis = [
    { emoji: "📋", label: "单据总数", value: s?.total, tone: "" },
    { emoji: "⏳", label: "草稿", value: s?.byStatus?.DRAFT, tone: "text-amber-600" },
    { emoji: "🚚", label: "运输中", value: inTransit, tone: "text-blue-600" },
    {
      emoji: "🤝",
      label: "待组履约",
      value: s?.extra?.pendingFulfillment,
      tone: "text-emerald-600",
    },
  ]

  const filter = STATUS_FILTERS[activeFilter]
  const filtered = filter.statuses
    ? (content ?? []).filter((o) => filter.statuses?.includes(o.status))
    : (content ?? [])

  return (
    <div className="space-y-5">
      {/* 页头 */}
      <div className="flex items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">调拨单</h1>
        </div>
        <div className="flex gap-2">
          <Button variant="ghost" size="sm">
            导出
          </Button>
          <Button size="sm" onClick={() => setCreateOpen(true)}>
            新建调拨单
          </Button>
        </div>
      </div>

      {/* KPI 统计（页面契约四件套之二的数据消费） */}
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        {kpis.map((k) => (
          <Card key={k.label} className="rounded-xl">
            <CardContent className="px-4 pt-3 pb-2.5">
              <div className="text-muted-foreground flex items-center gap-1.5 text-[11.5px] font-semibold">
                <span className="text-[15px] leading-none">{k.emoji}</span>
                {k.label}
              </div>
              <div className={`mt-0.5 font-mono text-2xl font-medium tracking-tight ${k.tone}`}>
                {stats.isLoading ? "–" : (k.value ?? 0)}
              </div>
            </CardContent>
          </Card>
        ))}
      </div>

      {/* 筛选 + 搜索 */}
      <div className="flex items-center gap-1.5">
        {STATUS_FILTERS.map((f, i) => (
          <button
            key={f.label}
            type="button"
            onClick={() => setActiveFilter(i)}
            className={`h-8 rounded-full border px-3.5 text-[13px] font-medium transition-colors ${
              i === activeFilter
                ? "border-transparent bg-primary/10 font-semibold text-primary"
                : "text-muted-foreground hover:text-foreground"
            }`}
          >
            {f.label}
          </button>
        ))}
      </div>

      {/* 列表 */}
      <Card className="overflow-hidden rounded-xl">
        <CardContent className="p-0">
          <DataTable
            columns={columns}
            data={filtered}
            isLoading={isLoading}
            error={error as Error | null}
            skeletonCols={7}
            onRowClick={(row) =>
              navigate({
                to: "/transfers/transfer-orders/$code",
                params: { code: row.transferOrderCode },
              })
            }
            pagination={pagination}
          />
        </CardContent>
      </Card>
      <p className="text-muted-foreground text-xs">
        共 {total} 条（筛选为当前页内过滤；服务端状态筛选待后端支持后切换）
      </p>

      <TransferOrderCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
