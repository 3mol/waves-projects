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
import { DocRef } from "@/features/common/doc-ref"
import { PurchaseReturnDialog } from "@/features/purchase/purchase-return-dialog"
import { usePurchaseReturnList, usePurchaseReturnStats } from "@/lib/queries/use-purchase"
import { PurchaseReturnStatusLabels } from "@/lib/schemas/common"
import type { PurchaseReturnResponse } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/purchase/returns/")({
  component: PurchaseReturnListPage,
})

const STATUS_FILTERS: { label: string; statuses?: string[] }[] = [
  { label: "全部" },
  { label: "草稿", statuses: ["DRAFT"] },
  { label: "已提交", statuses: ["SUBMITTED"] },
  { label: "已退货", statuses: ["RETURNED"] },
]

function calcReturnTotal(pr: PurchaseReturnResponse): number {
  return pr.items.reduce((sum, it) => sum + Number(it.unitPrice) * it.quantity, 0)
}

function PurchaseReturnListPage() {
  const [activeFilter, setActiveFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)

  const activeStatuses = STATUS_FILTERS[activeFilter]?.statuses
  const { content, pagination, setPage, isLoading, error } = usePurchaseReturnList(activeStatuses)
  const stats = usePurchaseReturnStats()
  const navigate = useNavigate()

  function handleFilterChange(idx: number) {
    setActiveFilter(idx)
    setPage(0)
  }

  const s = stats.data
  const byStatus = s?.byStatus ?? {}
  const kpis = [
    { emoji: "↩️", label: "退货单总数", value: s?.total ?? 0, tone: "" },
    { emoji: "📝", label: "草稿", value: byStatus.DRAFT ?? 0, tone: "" },
    {
      emoji: "⏳",
      label: "已提交待退",
      value: byStatus.SUBMITTED ?? 0,
      tone: "text-b2-accent",
    },
    {
      emoji: "✅",
      label: "已退货",
      value: byStatus.RETURNED ?? 0,
      tone: "text-emerald-600",
    },
  ]

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="采购退货"
        actions={
          <PermissionGate permission="purchase:return:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建退货单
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

      <B2Table<PurchaseReturnResponse>
        columns={[
          {
            key: "returnCode",
            header: "退货单号",
            cell: (pr) => <span className="font-mono text-xs">{pr.returnCode}</span>,
          },
          {
            key: "supplierCode",
            header: "供应商",
            cell: (pr) => <span className="font-mono text-xs">{pr.supplierCode}</span>,
          },
          {
            key: "purchaseOrderCode",
            header: "关联采购单",
            cell: (pr) => <DocRef type="purchase-order" code={pr.purchaseOrderCode} />,
          },
          {
            key: "items",
            header: "明细数",
            className: "text-right",
            cell: (pr) => <span className="font-mono">{pr.items.length}</span>,
          },
          {
            key: "total",
            header: "退货总额",
            className: "text-right",
            cell: (pr) => <span className="font-mono">{formatMoney(calcReturnTotal(pr))}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (pr) => <B2Badge status={pr.status} labels={PurchaseReturnStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(pr) => pr.returnCode}
        onRowClick={(pr) =>
          navigate({
            to: "/purchase/returns/$code",
            params: { code: pr.returnCode },
          })
        }
        emptyText="暂无采购退货单"
      />

      <PurchaseReturnDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
