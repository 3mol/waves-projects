import { DataTable } from "@/components/data-table/data-table"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { FulfillmentCreateDialog } from "@/features/transfers/fulfillment-create-dialog"
import { useTransferFulfillmentList } from "@/lib/queries/use-transfer"
import { TransferFulfillmentStatusLabels } from "@/lib/schemas/common"
import type { FulfillmentResponse } from "@/lib/schemas/transfer"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"

export const Route = createFileRoute("/_authed/transfers/fulfillments/")({
  component: FulfillmentListPage,
})

const columns: ColumnDef<FulfillmentResponse>[] = [
  {
    accessorKey: "fulfillmentCode",
    header: "履约单号",
    cell: ({ row }) => <span className="font-mono">{row.original.fulfillmentCode}</span>,
  },
  {
    accessorKey: "toWarehouseCode",
    header: "目的仓",
    cell: ({ row }) => <span className="font-mono">{row.original.toWarehouseCode}</span>,
  },
  {
    id: "members",
    header: "成员调拨单",
    cell: ({ row }) => `${row.original.memberOrderCodes.length} 张`,
  },
  {
    id: "boxes",
    header: "箱数",
    cell: ({ row }) => `${row.original.boxes.length} 箱`,
  },
  {
    accessorKey: "channelCode",
    header: "物流渠道",
    cell: ({ row }) => row.original.channelCode || "—",
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) => (
      <StatusBadge value={row.original.status} labelMap={TransferFulfillmentStatusLabels} />
    ),
  },
]

function FulfillmentListPage() {
  const { content, total, pagination, isLoading, error } = useTransferFulfillmentList()
  const navigate = useNavigate()
  const [createOpen, setCreateOpen] = useState(false)

  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between">
        <CardTitle>调拨履约（{total} 条）</CardTitle>
        <Button size="sm" onClick={() => setCreateOpen(true)}>
          新建履约
        </Button>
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
              to: "/transfers/fulfillments/$code",
              params: { code: row.fulfillmentCode },
            })
          }
          pagination={pagination}
        />
      </CardContent>
      <FulfillmentCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
    </Card>
  )
}
