import { createFileRoute } from "@tanstack/react-router"
import { useCategoryList } from "@/lib/queries/use-goods"
import { DataTable } from "@/components/data-table/data-table"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { formatDateTime } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { CategoryResponse } from "@/lib/schemas/goods"

export const Route = createFileRoute("/_authed/goods/categories/")({
  component: CategoryListPage,
})

const columns: ColumnDef<CategoryResponse>[] = [
  {
    accessorKey: "code",
    header: "分类编码",
    cell: ({ row }) => (
      <span className="font-mono">{row.original.code}</span>
    ),
  },
  {
    accessorKey: "name",
    header: "分类名称",
  },
  {
    accessorKey: "createdAt",
    header: "创建时间",
    cell: ({ row }) => formatDateTime(row.original.createdAt),
  },
  {
    accessorKey: "updatedAt",
    header: "更新时间",
    cell: ({ row }) => formatDateTime(row.original.updatedAt),
  },
]

function CategoryListPage() {
  const { data, isLoading, error } = useCategoryList()

  return (
    <Card>
      <CardHeader>
        <CardTitle>类目（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={4}
        />
      </CardContent>
    </Card>
  )
}
