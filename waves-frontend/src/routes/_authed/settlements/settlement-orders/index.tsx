import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useSettlementOrderList } from "@/lib/queries/use-settlement"
import {
  CounterpartyTypeLabels,
  SettlementDirectionLabels,
  SettlementOrderStatusLabels,
} from "@/lib/schemas/common"
import type { SettlementOrderResponse } from "@/lib/schemas/settlement"
import { formatDate, formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/settlements/settlement-orders/")({
  component: SettlementOrderListPage,
})

const columns: ColumnDef<SettlementOrderResponse>[] = [
  {
    accessorKey: "settlementOrderCode",
    header: "结算单号",
    cell: ({ row }) => <span className="font-mono">{row.original.settlementOrderCode}</span>,
  },
  {
    accessorKey: "direction",
    header: "方向",
    cell: ({ row }) => (
      <StatusBadge value={row.original.direction} labelMap={SettlementDirectionLabels} />
    ),
  },
  {
    accessorKey: "counterpartyType",
    header: "对手方类型",
    cell: ({ row }) =>
      CounterpartyTypeLabels[row.original.counterpartyType] ?? row.original.counterpartyType,
  },
  {
    accessorKey: "counterpartyName",
    header: "对手方",
    cell: ({ row }) => row.original.counterpartyName || "—",
  },
  {
    id: "period",
    header: "账期",
    cell: ({ row }) =>
      `${formatDate(row.original.periodStart)} ~ ${formatDate(row.original.periodEnd)}`,
  },
  {
    accessorKey: "totalAmount",
    header: "总金额",
    cell: ({ row }) => formatMoney(row.original.totalAmount),
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge value={row.original.status} labelMap={SettlementOrderStatusLabels} />
    ),
  },
]

function SettlementOrderListPage() {
  const { content, total, pagination, isLoading, error } = useSettlementOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>结算单（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={7}
          onRowClick={(row) =>
            navigate({
              to: "/settlements/settlement-orders/$code",
              params: { code: row.settlementOrderCode },
            })
          }
          pagination={pagination}
        />
      </CardContent>
    </Card>
  )
}
