import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useInboundOrderList } from "@/lib/queries/use-inventory"
import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  InboundOrderStatusLabels,
  InboundSourceTypeLabels,
} from "@/lib/schemas/common"
import type { ColumnDef } from "@tanstack/react-table"
import type { InboundOrderResponse } from "@/lib/schemas/inventory"

export const Route = createFileRoute("/_authed/inventory/inbound-orders/")({
  component: InboundOrderListPage,
})

const columns: ColumnDef<InboundOrderResponse>[] = [
  {
    accessorKey: "inboundOrderCode",
    header: "入库单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.inboundOrderCode}</span>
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
    accessorKey: "sourceType",
    header: "来源类型",
    cell: ({ row }) =>
      InboundSourceTypeLabels[row.original.sourceType] ??
      row.original.sourceType,
  },
  {
    accessorKey: "sourceCode",
    header: "来源单号",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.sourceCode || "—"}</span>
    ),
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
      <StatusBadge
        value={row.original.status}
        labelMap={InboundOrderStatusLabels}
      />
    ),
  },
]

function InboundOrderListPage() {
  const { data, isLoading, error } = useInboundOrderList()
  const navigate = useNavigate()

  return (
    <Card>
      <CardHeader>
        <CardTitle>入库单（{data?.length ?? 0} 条）</CardTitle>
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
              to: "/inventory/inbound-orders/$code",
              params: { code: row.inboundOrderCode },
            })
          }
        />
      </CardContent>
    </Card>
  )
}
