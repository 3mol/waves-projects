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
import { SettlementOrderDialog } from "@/features/settlements/settlement-order-dialog"
import { ApiError } from "@/lib/api/client"
import { createExportTask } from "@/lib/api/task"
import { useSettlementOrderList, useSettlementOrderStats } from "@/lib/queries/use-settlement"
import {
  CounterpartyTypeLabels,
  SettlementDirectionLabels,
  SettlementOrderStatusLabels,
} from "@/lib/schemas/common"
import type { SettlementOrderResponse } from "@/lib/schemas/settlement"
import { formatDate, formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/settlements/settlement-orders/")({
  component: SettlementOrderListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "已确认", statuses: ["CONFIRMED"] },
  { label: "待结清", statuses: ["RECONCILED", "PARTIALLY_PAID"] },
  { label: "已支付", statuses: ["PAID"] },
  { label: "已关闭", statuses: ["CLOSED"] },
  { label: "已取消", statuses: ["CANCELLED"] },
]

const DIRECTION_FILTERS: { label: string; direction?: string }[] = [
  { label: "全部方向" },
  { label: "应付", direction: "PAYABLE" },
  { label: "应收", direction: "RECEIVABLE" },
]

function SettlementOrderListPage() {
  const [statusFilter, setStatusFilter] = useState(0)
  const [directionFilter, setDirectionFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)
  const [exporting, setExporting] = useState(false)

  const statuses = STATUS_FILTERS[statusFilter]?.statuses
  const direction = DIRECTION_FILTERS[directionFilter]?.direction

  const { content, pagination, setPage, isLoading, error } = useSettlementOrderList({
    statuses,
    direction,
  })
  const stats = useSettlementOrderStats()
  const navigate = useNavigate()

  function handleStatusChange(idx: number) {
    setStatusFilter(idx)
    setPage(0)
  }

  function handleDirectionChange(idx: number) {
    setDirectionFilter(idx)
    setPage(0)
  }

  async function handleExport() {
    setExporting(true)
    try {
      const params: Record<string, string> = {}
      if (direction) params.direction = direction
      if (statuses?.length === 1) params.status = statuses[0]
      const task = await createExportTask("exporter.settlement.orders", params)
      toast.success(`已创建导出任务 ${task.taskCode}`)
      await navigate({ to: "/tasks" })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setExporting(false)
    }
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "📑", label: "结算单总数", value: s?.total ?? 0, tone: "" },
    {
      emoji: "📝",
      label: "草稿 / 已确认",
      value: (byStatus.DRAFT ?? 0) + (byStatus.CONFIRMED ?? 0),
      tone: "text-b2-accent",
    },
    {
      emoji: "💳",
      label: "待结清（已对账 / 部分支付）",
      value: (byStatus.RECONCILED ?? 0) + (byStatus.PARTIALLY_PAID ?? 0),
      tone: "text-amber-600",
    },
    {
      emoji: "✅",
      label: "已结清 / 已关闭",
      value: (byStatus.PAID ?? 0) + (byStatus.CLOSED ?? 0),
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="结算单"
        actions={
          <div className="flex items-center gap-2">
            <PermissionGate permission="settlement:report:export">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                disabled={exporting}
                onClick={handleExport}
              >
                {exporting ? "导出中..." : "异步导出"}
              </Button>
            </PermissionGate>
            <PermissionGate permission="settlement:order:write">
              <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
                新建结算单
              </Button>
            </PermissionGate>
          </div>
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

      <div className="flex flex-wrap items-center justify-between gap-2">
        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={statusFilter}
          onChange={handleStatusChange}
        />
        <FilterChips
          items={DIRECTION_FILTERS.map((f) => f.label)}
          active={directionFilter}
          onChange={handleDirectionChange}
        />
      </div>

      <B2Table<SettlementOrderResponse>
        columns={[
          {
            key: "settlementOrderCode",
            header: "结算单号",
            cell: (so) => <span className="font-mono text-xs">{so.settlementOrderCode}</span>,
          },
          {
            key: "direction",
            header: "方向",
            cell: (so) => <B2Badge status={so.direction} labels={SettlementDirectionLabels} />,
          },
          {
            key: "counterpartyType",
            header: "对手方类型",
            cell: (so) => CounterpartyTypeLabels[so.counterpartyType] ?? so.counterpartyType,
          },
          {
            key: "counterpartyName",
            header: "对手方",
            cell: (so) => so.counterpartyName || so.counterpartyCode || "—",
          },
          {
            key: "period",
            header: "账期",
            cell: (so) => (
              <span className="font-mono text-xs">
                {formatDate(so.periodStart)} ~ {formatDate(so.periodEnd)}
              </span>
            ),
          },
          {
            key: "totalAmount",
            header: "原币金额",
            className: "text-right",
            cell: (so) => (
              <span className="font-mono">
                {so.currencyCode && so.currencyCode !== "CNY" ? `${so.currencyCode} ` : ""}
                {formatMoney(so.totalAmount)}
              </span>
            ),
          },
          {
            key: "totalAmountBase",
            header: "本位币金额",
            className: "text-right",
            cell: (so) => (
              <span className="font-mono">
                {so.totalAmountBase != null
                  ? formatMoney(so.totalAmountBase)
                  : formatMoney(so.totalAmount)}
              </span>
            ),
          },
          {
            key: "paidAmount",
            header: "已结金额",
            className: "text-right",
            cell: (so) => <span className="font-mono">{formatMoney(so.paidAmount)}</span>,
          },
          {
            key: "fxGainLossBase",
            header: "汇兑损益",
            className: "text-right",
            cell: (so) => {
              const fx = Number(so.fxGainLossBase ?? 0)
              return (
                <span
                  className={`font-mono text-xs ${fx > 0 ? "text-emerald-600" : fx < 0 ? "text-destructive" : "text-muted-foreground"}`}
                >
                  {fx === 0 ? "—" : `${fx > 0 ? "+" : ""}${formatMoney(fx)}`}
                </span>
              )
            },
          },
          {
            key: "dueDate",
            header: "到期日",
            cell: (so) => (
              <span className="font-mono text-xs">{so.dueDate ? formatDate(so.dueDate) : "—"}</span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (so) => <B2Badge status={so.status} labels={SettlementOrderStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(so) => so.settlementOrderCode}
        onRowClick={(so) =>
          navigate({
            to: "/settlements/settlement-orders/$code",
            params: { code: so.settlementOrderCode },
          })
        }
        emptyText="暂无结算单"
      />

      <SettlementOrderDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
