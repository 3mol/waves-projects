import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useTransferOrderList } from "@/lib/queries/use-transfer"
import { TransferStatusLabels } from "@/lib/schemas/common"
import type { TransferOrderResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/")({
  component: TransferOrderListPage,
})

const columns: ColumnDef<TransferOrderResponse>[] = [
  {
    accessorKey: "transferOrderCode",
    header: "调拨单号",
    cell: ({ row }) => <span className="font-mono">{row.original.transferOrderCode}</span>,
  },
  {
    accessorKey: "fromWarehouseCode",
    header: "源仓",
    cell: ({ row }) => <span className="font-mono">{row.original.fromWarehouseCode}</span>,
  },
  {
    accessorKey: "toWarehouseCode",
    header: "目的仓",
    cell: ({ row }) => <span className="font-mono">{row.original.toWarehouseCode}</span>,
  },
  {
    id: "items",
    header: "SKU 数",
    cell: ({ row }) => row.original.items.length,
  },
  {
    id: "boxes",
    header: "箱数",
    cell: ({ row }) => row.original.boxes.length,
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => <StatusBadge value={row.original.status} labelMap={TransferStatusLabels} />,
  },
]

function TransferOrderListPage() {
  const { content, total, pagination, isLoading, error } = useTransferOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>调拨单（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={6}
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
  )
}
