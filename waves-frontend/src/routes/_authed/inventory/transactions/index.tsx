import { createFileRoute } from "@tanstack/react-router"
import { useInventoryTransactionList } from "@/lib/queries/use-inventory"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  InventoryTxTypeLabels,
  InventoryQtyTypeLabels,
} from "@/lib/schemas/common"
import { formatDateTime } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { InventoryTransaction } from "@/lib/schemas/inventory"

export const Route = createFileRoute("/_authed/inventory/transactions/")({
  component: InventoryTransactionListPage,
})

const columns: ColumnDef<InventoryTransaction>[] = [
  {
    accessorKey: "createdAt",
    header: "时间",
    cell: ({ row }) => (
      <span className="whitespace-nowrap">
        {formatDateTime(row.original.createdAt)}
      </span>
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
    accessorKey: "skuCode",
    header: "SKU",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.skuCode}</span>
    ),
  },
  {
    accessorKey: "txType",
    header: "变动类型",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.txType}
        labelMap={InventoryTxTypeLabels}
      />
    ),
  },
  {
    accessorKey: "qtyType",
    header: "数量类型",
    cell: ({ row }) =>
      InventoryQtyTypeLabels[row.original.qtyType] ?? row.original.qtyType,
  },
  {
    accessorKey: "quantity",
    header: "变动量",
    cell: ({ row }) => (
      <span className="font-mono text-right">{row.original.quantity}</span>
    ),
  },
  {
    accessorKey: "balanceBefore",
    header: "变动前",
    cell: ({ row }) => (
      <span className="font-mono text-right">{row.original.balanceBefore}</span>
    ),
  },
  {
    accessorKey: "balanceAfter",
    header: "变动后",
    cell: ({ row }) => (
      <span className="font-mono text-right">{row.original.balanceAfter}</span>
    ),
  },
  {
    accessorKey: "referenceType",
    header: "来源类型",
    cell: ({ row }) => row.original.referenceType || "—",
  },
  {
    accessorKey: "referenceCode",
    header: "来源单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.referenceCode || "—"}</span>
    ),
  },
]

function InventoryTransactionListPage() {
  const { data, isLoading, error } = useInventoryTransactionList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>库存日志（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={10}
        />
      </CardContent>
    </Card>
  )
}
