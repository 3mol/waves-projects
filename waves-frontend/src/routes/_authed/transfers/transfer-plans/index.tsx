import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  B2Badge,
  type B2Pagination,
  B2Table,
  FilterChips,
  KpiCard,
  auditTimeColumn,
} from "@/features/common/b2"
import { QuotaImportDialog } from "@/features/transfers/quota-import-dialog"
import { useTransferPlanList, useTransferPlanStats } from "@/lib/queries/use-transfer"
import { TransferPlanStatusLabels } from "@/lib/schemas/common"
import type { TransferPlanResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/transfers/transfer-plans/")({
  component: TransferPlanListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "已提交", statuses: ["SUBMITTED"] },
  { label: "执行中", statuses: ["PERFORMING"] },
  { label: "已完结", statuses: ["FINISHED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

function TransferPlanListPage() {
  const [quotaImportOpen, setQuotaImportOpen] = useState(false)
  const [activeFilter, setActiveFilter] = useState(0)
  const activeStatuses = STATUS_FILTERS[activeFilter].statuses
  const { content, total, pagination, isLoading, error } = useTransferPlanList(activeStatuses)
  const stats = useTransferPlanStats()
  const navigate = useNavigate()

  // KPI 卡（四件套之二数据；emoji 仅此处锚点）
  const s = stats.data
  const active = (s?.byStatus?.SUBMITTED ?? 0) + (s?.byStatus?.PERFORMING ?? 0)
  const kpis = [
    { emoji: "📋", label: "计划总数", value: s?.total ?? 0, tone: "" },
    { emoji: "⏳", label: "草稿", value: s?.byStatus?.DRAFT ?? 0, tone: "text-amber-600" },
    { emoji: "🚚", label: "执行中", value: active, tone: "text-b2-accent" },
    { emoji: "📦", label: "已完结", value: s?.byStatus?.FINISHED ?? 0, tone: "text-emerald-600" },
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
        <h1 className="text-2xl font-bold tracking-tight">调拨计划</h1>
        <div className="flex gap-2">
          <PermissionGate permission="transfer:plan:write">
            <Button
              variant="outline"
              size="sm"
              className="rounded-lg"
              onClick={() => setQuotaImportOpen(true)}
            >
              导入额度
            </Button>
          </PermissionGate>
        </div>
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

      <B2Table<TransferPlanResponse>
        columns={[
          {
            key: "code",
            header: "计划编码",
            cell: (p) => <span className="font-mono text-xs">{p.transferPlanCode}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (p) => <B2Badge status={p.status} labels={TransferPlanStatusLabels} />,
          },
          {
            key: "batches",
            header: "额度批次",
            cell: (p) => <span className="font-mono">{p.batches.length} 批</span>,
          },
          {
            key: "remark",
            header: "备注",
            cell: (p) => <span className="text-muted-foreground text-xs">{p.remark || "—"}</span>,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        rowKey={(p) => p.transferPlanCode}
        onRowClick={(row) =>
          navigate({
            to: "/transfers/transfer-plans/$code",
            params: { code: row.transferPlanCode },
          })
        }
        emptyText="暂无调拨计划"
      />

      <QuotaImportDialog open={quotaImportOpen} onOpenChange={setQuotaImportOpen} />
    </div>
  )
}
