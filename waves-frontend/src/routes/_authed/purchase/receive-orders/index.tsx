import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useReceiveOrderList } from "@/lib/queries/use-purchase"
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import type { ReceiveOrderResponse } from "@/lib/schemas/purchase"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/purchase/receive-orders/")({
  component: ReceiveOrderListPage,
})

const columns: ColumnDef<ReceiveOrderResponse>[] = [
  {
    accessorKey: "receiveOrderCode",
    header: "收货单号",
    cell: ({ row }) => <span className="font-mono">{row.original.receiveOrderCode}</span>,
  },
  {
    accessorKey: "supplierCode",
    header: "供应商",
    cell: ({ row }) => <span className="font-mono">{row.original.supplierCode}</span>,
  },
  {
    accessorKey: "warehouseCode",
    header: "仓库",
    cell: ({ row }) => <span className="font-mono">{row.original.warehouseCode}</span>,
  },
  {
    id: "items",
    header: "明细数",
    cell: ({ row }) => row.original.items.length,
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge value={row.original.status} labelMap={ReceiveOrderStatusLabels} />
    ),
  },
]

function ReceiveOrderListPage() {
  const { content, total, pagination, isLoading, error } = useReceiveOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>收货单（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={5}
          onRowClick={(row) =>
            navigate({
              to: "/purchase/receive-orders/$code",
              params: { code: row.receiveOrderCode },
            })
          }
          pagination={pagination}
        />
      </CardContent>
    </Card>
  )
}
