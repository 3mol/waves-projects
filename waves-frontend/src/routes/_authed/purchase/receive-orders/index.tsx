import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useReceiveOrderList } from "@/lib/queries/use-purchase"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import type { ColumnDef } from "@tanstack/react-table"
import type { ReceiveOrderResponse } from "@/lib/schemas/purchase"

export const Route = createFileRoute("/_authed/purchase/receive-orders/")({
  component: ReceiveOrderListPage,
})

const columns: ColumnDef<ReceiveOrderResponse>[] = [
  {
    accessorKey: "receiveOrderCode",
    header: "收货单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.receiveOrderCode}</span>
    ),
  },
  {
    accessorKey: "supplierCode",
    header: "供应商",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.supplierCode}</span>
    ),
  },
  {
    accessorKey: "warehouseCode",
    header: "仓库",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.warehouseCode}</span>
    ),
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
      <StatusBadge
        value={row.original.status}
        labelMap={ReceiveOrderStatusLabels}
      />
    ),
  },
]

function ReceiveOrderListPage() {
  const { data, isLoading, error } = useReceiveOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>收货单（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={5}
          onRowClick={row =>
            navigate({
              to: "/purchase/receive-orders/$code",
              params: { code: row.receiveOrderCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
