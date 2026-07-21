import { DataTable } from "@/components/data-table/data-table"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useFreightTemplateList } from "@/lib/queries/use-logistics"
import type { FreightTemplateResponse } from "@/lib/schemas/logistics"
import { formatMoney } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/logistics/freight-templates/")({
  component: FreightTemplateListPage,
})

const columns: ColumnDef<FreightTemplateResponse>[] = [
  {
    accessorKey: "code",
    header: "模板编码",
    cell: ({ row }) => <span className="font-mono">{row.original.code}</span>,
  },
  {
    accessorKey: "channelCode",
    header: "渠道",
    cell: ({ row }) => <span className="font-mono">{row.original.channelCode}</span>,
  },
  {
    accessorKey: "destinationZone",
    header: "目的区域",
    cell: ({ row }) => row.original.destinationZone || "—",
  },
  {
    accessorKey: "firstWeight",
    header: "首重",
    cell: ({ row }) => (
      <span className="font-mono text-right">{formatMoney(row.original.firstWeight)}</span>
    ),
  },
  {
    accessorKey: "firstWeightPrice",
    header: "首重运费",
    cell: ({ row }) => (
      <span className="font-mono text-right">{formatMoney(row.original.firstWeightPrice)}</span>
    ),
  },
  {
    accessorKey: "additionalWeight",
    header: "续重单位",
    cell: ({ row }) => (
      <span className="font-mono text-right">{formatMoney(row.original.additionalWeight)}</span>
    ),
  },
  {
    accessorKey: "additionalWeightPrice",
    header: "续重运费",
    cell: ({ row }) => (
      <span className="font-mono text-right">
        {formatMoney(row.original.additionalWeightPrice)}
      </span>
    ),
  },
]

function FreightTemplateListPage() {
  const { content, total, pagination, isLoading, error } = useFreightTemplateList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>运费模板（{total} 条）</CardTitle>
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
      </CardContent>
    </Card>
  )
}
