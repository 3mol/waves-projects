import { Button } from "@/components/ui/button"
import { B2Badge, type B2Pagination, B2Table, FilterChips, KpiCard } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { TransferOrderCreateDialog } from "@/features/transfers/transfer-order-create-dialog"
import { useTransferOrderList, useTransferOrderStats } from "@/lib/queries/use-transfer"
import { TransferStatusLabels } from "@/lib/schemas/common"
import type { TransferOrderResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/")({
  component: TransferOrderListPage,
})

/** 状态分组 → 筛选 chip（B2：全部/草稿/已确认/运输中/已完成/已取消）。 */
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

function TransferOrderListPage() {
  const { content, total, pagination, isLoading, error } = useTransferOrderList()
  const stats = useTransferOrderStats()
  const navigate = useNavigate()
  const [createOpen, setCreateOpen] = useState(false)
  const [activeFilter, setActiveFilter] = useState(0)

  // KPI 卡（B2：total / 草稿 / 在途 / 待组履约；emoji 仅此处，低调锚点）
  const s = stats.data
  const inTransit = (s?.byStatus?.DISPATCHING ?? 0) + (s?.byStatus?.IN_TRANSIT ?? 0)
  const kpis = [
    { emoji: "📋", label: "单据总数", value: s?.total ?? 0, tone: "" },
    { emoji: "⏳", label: "草稿", value: s?.byStatus?.DRAFT ?? 0, tone: "text-amber-600" },
    { emoji: "🚚", label: "运输中", value: inTransit, tone: "text-b2-accent" },
    {
      emoji: "🤝",
      label: "待组履约",
      value: s?.extra?.pendingFulfillment ?? 0,
      tone: "text-emerald-600",
    },
  ]

  const filter = STATUS_FILTERS[activeFilter]
  const filtered = filter.statuses
    ? (content ?? []).filter((o) => filter.statuses?.includes(o.status))
    : (content ?? [])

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
      {/* 页头（B2：左标题右操作） */}
      <div className="flex items-end justify-between gap-4 pb-1">
        <h1 className="text-2xl font-bold tracking-tight">调拨单</h1>
        <div className="flex gap-2">
          <Button variant="ghost" size="sm" className="rounded-lg">
            导出
          </Button>
          <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
            新建调拨单
          </Button>
        </div>
      </div>

      {/* KPI 统计（页面契约四件套之二的数据消费；B2 卡：圆角 12 + 描边 + emoji 锚点 + mono 大数字） */}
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

      {/* 筛选 chip（B2：胶囊、选中 accent-soft 底） */}
      <FilterChips
        items={STATUS_FILTERS.map((f) => f.label)}
        active={activeFilter}
        onChange={setActiveFilter}
      />

      {/* 列表（B2：panel 圆角 12、表头 paper 底、行 hover、底部 pager 含页码按钮与每页条数） */}
      <B2Table<TransferOrderResponse>
        columns={[
          {
            key: "code",
            header: "调拨单号",
            cell: (o) => <span className="font-mono text-xs">{o.transferOrderCode}</span>,
          },
          {
            key: "route",
            header: "路线",
            cell: (o) => (
              <span className="text-muted-foreground font-mono text-xs">
                <span className="text-foreground font-medium">{o.fromWarehouseCode}</span>
                {" → "}
                <span className="text-foreground font-medium">{o.toWarehouseCode}</span>
              </span>
            ),
          },
          {
            key: "plan",
            header: "关联计划",
            cell: (o) => <DocRef type="transfer-plan" code={o.transferPlanCode} />,
          },
          {
            key: "fulfillment",
            header: "履约",
            cell: (o) => <DocRef type="transfer-fulfillment" code={o.fulfillmentCode} />,
          },
          {
            key: "skus",
            header: "SKU",
            className: "text-right",
            cell: (o) => <span className="font-mono">{o.items.length}</span>,
          },
          {
            key: "boxes",
            header: "箱",
            className: "text-right",
            cell: (o) => <span className="font-mono">{o.boxes.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (o) => <B2Badge status={o.status} labels={TransferStatusLabels} />,
          },
        ]}
        data={filtered}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        onRowClick={(row) =>
          navigate({
            to: "/transfers/transfer-orders/$code",
            params: { code: row.transferOrderCode },
          })
        }
        rowKey={(o) => o.transferOrderCode}
        emptyText="暂无调拨单"
      />
      <p className="text-muted-foreground text-xs">
        筛选为当前页内过滤；服务端状态筛选待后端 list 端点支持 status 参数后切换
      </p>

      <TransferOrderCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
