import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useSalesOrderList } from "@/lib/queries/use-order"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  SalesOrderStatusLabels,
  SalesPlatformLabels,
} from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { SalesOrderResponse } from "@/lib/schemas/order"

export const Route = createFileRoute("/_authed/orders/sales-orders/")({
  component: SalesOrderListPage,
})

const columns: ColumnDef<SalesOrderResponse>[] = [
  {
    accessorKey: "salesOrderCode",
    header: "销售单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.salesOrderCode}</span>
    ),
  },
  {
    accessorKey: "platformOrderNo",
    header: "平台订单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.platformOrderNo || "—"}</span>
    ),
  },
  {
    accessorKey: "salesPlatform",
    header: "销售平台",
    cell: ({ row }) => SalesPlatformLabels[row.original.salesPlatform],
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.status}
        labelMap={SalesOrderStatusLabels}
      />
    ),
  },
  {
    accessorKey: "totalAmount",
    header: "总金额",
    cell: ({ row }) => formatMoney(row.original.totalAmount),
  },
  {
    id: "items",
    header: "明细数",
    cell: ({ row }) => row.original.items.length,
  },
]

function SalesOrderListPage() {
  const { data, isLoading, error } = useSalesOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>销售订单（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={6}
          onRowClick={row =>
            navigate({
              to: "/orders/sales-orders/$code",
              params: { code: row.salesOrderCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
