import { DataTable } from "@/components/data-table/data-table"
import { Badge } from "@/components/ui/badge"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { useSupplierList } from "@/lib/queries/use-purchase"
import type { SupplierResponse } from "@/lib/schemas/purchase"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"

export const Route = createFileRoute("/_authed/purchase/suppliers/")({
  component: SupplierListPage,
})

const columns: ColumnDef<SupplierResponse>[] = [
  {
    accessorKey: "code",
    header: "供应商编码",
    cell: ({ row }) => <span className="font-mono">{row.original.code}</span>,
  },
  {
    accessorKey: "name",
    header: "名称",
  },
  {
    accessorKey: "contactName",
    header: "联系人",
    cell: ({ row }) => row.original.contactName || "—",
  },
  {
    accessorKey: "contactPhone",
    header: "电话",
    cell: ({ row }) => row.original.contactPhone || "—",
  },
  {
    accessorKey: "address",
    header: "地址",
    cell: ({ row }) => row.original.address || "—",
  },
  {
    accessorKey: "status",
    header: "状态",
    cell: ({ row }) =>
      row.original.status === 1 ? (
        <Badge variant="outline">启用</Badge>
      ) : (
        <Badge variant="secondary">停用</Badge>
      ),
  },
]

function SupplierListPage() {
  const { content, total, pagination, isLoading, error } = useSupplierList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>供应商（{total} 条）</CardTitle>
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
