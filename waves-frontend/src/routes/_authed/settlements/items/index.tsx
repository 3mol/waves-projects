import { createFileRoute } from "@tanstack/react-router"
import { useSettlementItemList } from "@/lib/queries/use-settlement"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  SettlementDirectionLabels,
  CounterpartyTypeLabels,
  SettlementSourceTypeLabels,
} from "@/lib/schemas/common"
import { formatMoney, formatDateTime } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { SettlementItem } from "@/lib/schemas/settlement"

export const Route = createFileRoute("/_authed/settlements/items/")({
  component: SettlementItemListPage,
})

const columns: ColumnDef<SettlementItem>[] = [
  {
    accessorKey: "itemCode",
    header: "明细号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.itemCode}</span>
    ),
  },
  {
    accessorKey: "direction",
    header: "方向",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.direction}
        labelMap={SettlementDirectionLabels}
      />
    ),
  },
  {
    accessorKey: "counterpartyType",
    header: "对手方类型",
    cell: ({ row }) =>
      CounterpartyTypeLabels[row.original.counterpartyType] ??
      row.original.counterpartyType,
  },
  {
    accessorKey: "counterpartyCode",
    header: "对手方编码",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.counterpartyCode}</span>
    ),
  },
  {
    accessorKey: "sourceType",
    header: "来源类型",
    cell: ({ row }) =>
      SettlementSourceTypeLabels[row.original.sourceType] ??
      row.original.sourceType,
  },
  {
    accessorKey: "sourceCode",
    header: "来源单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.sourceCode}</span>
    ),
  },
  {
    accessorKey: "amount",
    header: "金额",
    cell: ({ row }) => (
      <span className="text-right font-mono">
        {formatMoney(row.original.amount)}
      </span>
    ),
  },
  {
    accessorKey: "settlementOrderCode",
    header: "所属结算单",
    cell: ({ row }) => (
      <span className="font-mono">
        {row.original.settlementOrderCode || "—"}
      </span>
    ),
  },
  {
    accessorKey: "billedAt",
    header: "记账时间",
    cell: ({ row }) => formatDateTime(row.original.billedAt),
  },
]

function SettlementItemListPage() {
  const { data, isLoading, error } = useSettlementItemList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>结算明细（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={9}
        />
      </CardContent>
    </Card>
  )
}
