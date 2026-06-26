import { createFileRoute } from "@tanstack/react-router"
import { usePaymentList } from "@/lib/queries/use-settlement"
import { DataTable } from "@/components/data-table/data-table"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  PaymentDirectionLabels,
  PaymentChannelLabels,
} from "@/lib/schemas/common"
import { formatMoney, formatDateTime } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { Payment } from "@/lib/schemas/settlement"

export const Route = createFileRoute("/_authed/settlements/payments/")({
  component: PaymentListPage,
})

const columns: ColumnDef<Payment>[] = [
  {
    accessorKey: "paymentCode",
    header: "付款号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.paymentCode}</span>
    ),
  },
  {
    accessorKey: "settlementOrderCode",
    header: "所属结算单",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.settlementOrderCode}</span>
    ),
  },
  {
    accessorKey: "direction",
    header: "方向",
    cell: ({ row }) => PaymentDirectionLabels[row.original.direction],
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
    accessorKey: "channel",
    header: "渠道",
    cell: ({ row }) => PaymentChannelLabels[row.original.channel],
  },
  {
    accessorKey: "voucherNo",
    header: "凭证号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.voucherNo || "—"}</span>
    ),
  },
  {
    accessorKey: "paidAt",
    header: "付款时间",
    cell: ({ row }) => formatDateTime(row.original.paidAt),
  },
]

function PaymentListPage() {
  const { data, isLoading, error } = usePaymentList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>付款记录（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={7}
        />
      </CardContent>
    </Card>
  )
}
