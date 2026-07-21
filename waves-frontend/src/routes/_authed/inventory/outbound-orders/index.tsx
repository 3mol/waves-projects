import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useOutboundOrderList } from "@/lib/queries/use-inventory"
import { OutboundOrderStatusLabels, OutboundSourceTypeLabels } from "@/lib/schemas/common"
import type { OutboundOrderResponse } from "@/lib/schemas/inventory"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/inventory/outbound-orders/")({
  component: OutboundOrderListPage,
})

const columns: ColumnDef<OutboundOrderResponse>[] = [
  {
    accessorKey: "outboundOrderCode",
    header: "出库单号",
    cell: ({ row }) => <span className="font-mono">{row.original.outboundOrderCode}</span>,
  },
  {
    accessorKey: "warehouseCode",
    header: "仓库",
    cell: ({ row }) => <span className="font-mono">{row.original.warehouseCode}</span>,
  },
  {
    accessorKey: "sourceType",
    header: "来源类型",
    cell: ({ row }) => OutboundSourceTypeLabels[row.original.sourceType] ?? row.original.sourceType,
  },
  {
    accessorKey: "sourceCode",
    header: "来源单号",
    cell: ({ row }) => <span className="font-mono">{row.original.sourceCode || "—"}</span>,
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
      <StatusBadge value={row.original.status} labelMap={OutboundOrderStatusLabels} />
    ),
  },
]

function OutboundOrderListPage() {
  const { content, total, pagination, isLoading, error } = useOutboundOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>出库单（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={6}
          onRowClick={(row) =>
            navigate({
              to: "/inventory/outbound-orders/$code",
              params: { code: row.outboundOrderCode },
            })
          }
          pagination={pagination}
        />
      </CardContent>
    </Card>
  )
}
