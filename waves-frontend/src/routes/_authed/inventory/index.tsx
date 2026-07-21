import { DataTable } from "@/components/data-table/data-table"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useInventoryList } from "@/lib/queries/use-inventory"
import { WarehouseTypeLabels } from "@/lib/schemas/common"
import type { InventoryResponse } from "@/lib/schemas/inventory"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/inventory/")({
  component: InventoryListPage,
})

const columns: ColumnDef<InventoryResponse>[] = [
  {
    accessorKey: "warehouseCode",
    header: "仓库编码",
    cell: ({ row }) => <span className="font-mono">{row.original.warehouseCode}</span>,
  },
  {
    accessorKey: "skuCode",
    header: "SKU 编码",
    cell: ({ row }) => <span className="font-mono">{row.original.skuCode}</span>,
  },
  {
    accessorKey: "availableQty",
    header: "可用",
    cell: ({ row }) => row.original.availableQty,
  },
  {
    accessorKey: "lockedQty",
    header: "锁定",
    cell: ({ row }) => <span className="text-amber-600">{row.original.lockedQty}</span>,
  },
  {
    accessorKey: "inTransitQty",
    header: "在途",
    cell: ({ row }) => <span className="text-blue-600">{row.original.inTransitQty}</span>,
  },
  {
    accessorKey: "unavailableQty",
    header: "不可用",
    cell: ({ row }) => <span className="text-muted-foreground">{row.original.unavailableQty}</span>,
  },
  {
    accessorKey: "totalQty",
    header: "总量",
    cell: ({ row }) => <span className="font-medium">{row.original.totalQty}</span>,
  },
]

function InventoryListPage() {
  const { content, total, pagination, isLoading, error } = useInventoryList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>库存查询（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={7}
          pagination={pagination}
        />
        <p className="text-muted-foreground mt-4 text-xs">
          仓库类型字典：
          {Object.entries(WarehouseTypeLabels)
            .map(([k, v]) => `${k}=${v}`)
            .join("，")}
        </p>
      </CardContent>
    </Card>
  )
}
