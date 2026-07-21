import { DataTable } from "@/components/data-table/data-table"
import { Badge } from "@/components/ui/badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useLogisticsChannelList } from "@/lib/queries/use-logistics"
import { ChannelTypeLabels } from "@/lib/schemas/common"
import type { LogisticsChannelResponse } from "@/lib/schemas/logistics"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/logistics/channels/")({
  component: LogisticsChannelListPage,
})

const columns: ColumnDef<LogisticsChannelResponse>[] = [
  {
    accessorKey: "code",
    header: "渠道编码",
    cell: ({ row }) => <span className="font-mono">{row.original.code}</span>,
  },
  {
    accessorKey: "name",
    header: "渠道名称",
  },
  {
    accessorKey: "carrier",
    header: "承运商",
  },
  {
    accessorKey: "type",
    header: "类型",
    cell: ({ row }) => ChannelTypeLabels[row.original.type] ?? row.original.type,
  },
  {
    accessorKey: "supportedLogisticsAttributes",
    header: "支持属性",
    cell: ({ row }) =>
      row.original.supportedLogisticsAttributes.length === 0 ? (
        "—"
      ) : (
        <div className="flex flex-wrap gap-1">
          {row.original.supportedLogisticsAttributes.map((a) => (
            <Badge key={a} variant="outline" className="text-xs">
              {a}
            </Badge>
          ))}
        </div>
      ),
  },
  {
    accessorKey: "enabled",
    header: "状态",
    cell: ({ row }) =>
      row.original.enabled ? (
        <Badge variant="outline">启用</Badge>
      ) : (
        <Badge variant="secondary">停用</Badge>
      ),
  },
]

function LogisticsChannelListPage() {
  const { content, total, pagination, isLoading, error } = useLogisticsChannelList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>物流渠道（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={6}
          pagination={pagination}
        />
      </CardContent>
    </Card>
  )
}
