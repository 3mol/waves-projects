import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { usePackageList } from "@/lib/queries/use-order"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { PackageStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { PackageResponse } from "@/lib/schemas/order"

export const Route = createFileRoute("/_authed/orders/packages/")({
  component: PackageListPage,
})

const columns: ColumnDef<PackageResponse>[] = [
  {
    accessorKey: "packageCode",
    header: "包裹号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.packageCode}</span>
    ),
  },
  {
    accessorKey: "fulfillmentOrderCode",
    header: "履约单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.fulfillmentOrderCode}</span>
    ),
  },
  {
    accessorKey: "shipmentCode",
    header: "运单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.shipmentCode || "—"}</span>
    ),
  },
  {
    accessorKey: "weight",
    header: "重量",
    cell: ({ row }) =>
      row.original.weight != null ? formatMoney(row.original.weight) : "—",
  },
  {
    id: "items",
    header: "SKU 数",
    cell: ({ row }) => row.original.items.length,
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.status}
        labelMap={PackageStatusLabels}
      />
    ),
  },
]

function PackageListPage() {
  const { data, isLoading, error } = usePackageList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>包裹（{data?.length ?? 0} 条）</CardTitle>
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
              to: "/orders/packages/$code",
              params: { code: row.packageCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
