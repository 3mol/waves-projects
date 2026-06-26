import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useFulfillmentOrderList } from "@/lib/queries/use-order"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { FulfillmentStatusLabels } from "@/lib/schemas/common"
import type { ColumnDef } from "@tanstack/react-table"
import type { FulfillmentOrderResponse } from "@/lib/schemas/order"

export const Route = createFileRoute("/_authed/orders/fulfillment-orders/")({
  component: FulfillmentOrderListPage,
})

const columns: ColumnDef<FulfillmentOrderResponse>[] = [
  {
    accessorKey: "fulfillmentOrderCode",
    header: "履约单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.fulfillmentOrderCode}</span>
    ),
  },
  {
    accessorKey: "salesOrderCode",
    header: "销售单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.salesOrderCode}</span>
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
    accessorKey: "outboundOrderCode",
    header: "出库单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.outboundOrderCode || "—"}</span>
    ),
  },
  {
    id: "items",
    header: "SKU 数",
    cell: ({ row }) => row.original.items.length,
  },
  {
    id: "packages",
    header: "包裹数",
    cell: ({ row }) => row.original.packages.length,
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.status}
        labelMap={FulfillmentStatusLabels}
      />
    ),
  },
]

function FulfillmentOrderListPage() {
  const { data, isLoading, error } = useFulfillmentOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>履约订单（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={7}
          onRowClick={row =>
            navigate({
              to: "/orders/fulfillment-orders/$code",
              params: { code: row.fulfillmentOrderCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
