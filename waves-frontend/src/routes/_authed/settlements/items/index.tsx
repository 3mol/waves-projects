import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table, FilterChips, auditTimeColumn } from "@/features/common/b2"
import { DocRef, resolveSourceDocType } from "@/features/common/doc-ref"
import { SettlementItemDialog } from "@/features/settlements/settlement-item-dialog"
import { useSettlementItemList } from "@/lib/queries/use-settlement"
import {
  CounterpartyTypeLabels,
  SettlementDirectionLabels,
  SettlementSourceTypeLabels,
} from "@/lib/schemas/common"
import type { SettlementItem } from "@/lib/schemas/settlement"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/settlements/items/")({
  component: SettlementItemListPage,
})

const BILLING_FILTERS: { label: string; unbilled?: boolean }[] = [
  { label: "全部" },
  { label: "未出账", unbilled: true },
]

const DIRECTION_FILTERS: { label: string; direction?: string }[] = [
  { label: "全部方向" },
  { label: "应付", direction: "PAYABLE" },
  { label: "应收", direction: "RECEIVABLE" },
]

function SettlementItemListPage() {
  const [billingFilter, setBillingFilter] = useState(0)
  const [directionFilter, setDirectionFilter] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)

  const unbilled = BILLING_FILTERS[billingFilter]?.unbilled
  const direction = DIRECTION_FILTERS[directionFilter]?.direction

  const { content, pagination, setPage, isLoading, error } = useSettlementItemList({
    unbilled,
    direction,
  })

  function handleBillingChange(idx: number) {
    setBillingFilter(idx)
    setPage(0)
  }

  function handleDirectionChange(idx: number) {
    setDirectionFilter(idx)
    setPage(0)
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="结算明细"
        actions={
          <PermissionGate permission="settlement:item:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              手工录入明细
            </Button>
          </PermissionGate>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-2">
        <FilterChips
          items={BILLING_FILTERS.map((f) => f.label)}
          active={billingFilter}
          onChange={handleBillingChange}
        />
        <FilterChips
          items={DIRECTION_FILTERS.map((f) => f.label)}
          active={directionFilter}
          onChange={handleDirectionChange}
        />
      </div>

      <B2Table<SettlementItem>
        columns={[
          {
            key: "itemCode",
            header: "明细号",
            cell: (it) => <span className="font-mono text-xs">{it.itemCode}</span>,
          },
          {
            key: "direction",
            header: "方向",
            cell: (it) => <B2Badge status={it.direction} labels={SettlementDirectionLabels} />,
          },
          {
            key: "counterpartyType",
            header: "对手方类型",
            cell: (it) => CounterpartyTypeLabels[it.counterpartyType] ?? it.counterpartyType,
          },
          {
            key: "counterpartyCode",
            header: "对手方编码",
            cell: (it) => <span className="font-mono text-xs">{it.counterpartyCode}</span>,
          },
          {
            key: "sourceType",
            header: "来源类型",
            cell: (it) => SettlementSourceTypeLabels[it.sourceType] ?? it.sourceType,
          },
          {
            key: "sourceCode",
            header: "来源单号",
            cell: (it) => (
              <DocRef
                type={resolveSourceDocType(it.sourceType, it.sourceCode)}
                code={it.sourceCode}
              />
            ),
          },
          {
            key: "amount",
            header: "金额",
            className: "text-right",
            cell: (it) => <span className="font-mono">{formatMoney(it.amount)}</span>,
          },
          {
            key: "settlementOrderCode",
            header: "所属结算单",
            cell: (it) => <DocRef type="settlement-order" code={it.settlementOrderCode} />,
          },
          {
            key: "billedAt",
            header: "记账时间",
            cell: (it) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(it.billedAt)}
              </span>
            ),
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(it) => it.itemCode}
        emptyText="暂无结算明细"
      />

      <SettlementItemDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
