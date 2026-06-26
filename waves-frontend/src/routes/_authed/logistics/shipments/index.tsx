import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useShipmentList } from "@/lib/queries/use-logistics"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { ShipmentStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { ShipmentResponse } from "@/lib/schemas/logistics"

export const Route = createFileRoute("/_authed/logistics/shipments/")({
  component: ShipmentListPage,
})

const columns: ColumnDef<ShipmentResponse>[] = [
  {
    accessorKey: "shipmentCode",
    header: "运单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.shipmentCode}</span>
    ),
  },
  {
    accessorKey: "trackingNo",
    header: "跟踪号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.trackingNo || "—"}</span>
    ),
  },
  {
    accessorKey: "packageCode",
    header: "包裹号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.packageCode}</span>
    ),
  },
  {
    accessorKey: "channelCode",
    header: "渠道",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.channelCode}</span>
    ),
  },
  {
    accessorKey: "destinationCountry",
    header: "目的国",
    cell: ({ row }) => row.original.destinationCountry || "—",
  },
  {
    accessorKey: "weight",
    header: "重量",
    cell: ({ row }) =>
      row.original.weight ? `${row.original.weight} kg` : "—",
  },
  {
    accessorKey: "freight",
    header: "运费",
    cell: ({ row }) => formatMoney(row.original.freight),
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge
        value={row.original.status}
        labelMap={ShipmentStatusLabels}
      />
    ),
  },
]

function ShipmentListPage() {
  const { data, isLoading, error } = useShipmentList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>运单（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={8}
          onRowClick={row =>
            navigate({
              to: "/logistics/shipments/$code",
              params: { code: row.shipmentCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
