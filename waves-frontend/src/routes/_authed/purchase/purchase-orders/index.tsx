import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { usePurchaseOrderList } from "@/lib/queries/use-purchase"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { PurchaseOrderStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"

export const Route = createFileRoute("/_authed/purchase/purchase-orders/")({
  component: PurchaseOrderListPage,
})

const columns: ColumnDef<PurchaseOrderResponse>[] = [
  {
    accessorKey: "purchaseOrderCode",
    header: "采购单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.purchaseOrderCode}</span>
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
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.status}
        labelMap={PurchaseOrderStatusLabels}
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

function PurchaseOrderListPage() {
  const { data, isLoading, error } = usePurchaseOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>采购单（{data?.length ?? 0} 条）</CardTitle>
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
              to: "/purchase/purchase-orders/$code",
              params: { code: row.purchaseOrderCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
