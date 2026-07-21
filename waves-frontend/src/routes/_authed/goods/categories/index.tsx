import { useState } from "react"
import { createFileRoute } from "@tanstack/react-router"
import { useQueryClient } from "@tanstack/react-query"
import { toast } from "sonner"
import { useCategoryList } from "@/lib/queries/use-goods"
import { updateCategoryByCode } from "@/lib/api/goods"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import { DataTable } from "@/components/data-table/data-table"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { formatDateTime } from "@/lib/utils"
import type { ColumnDef } from "@tanstack/react-table"
import type { CategoryResponse } from "@/lib/schemas/goods"

export const Route = createFileRoute("/_authed/goods/categories/")({
  component: CategoryListPage,
})

const PAGE_SIZE = 20

function CategoryListPage() {
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(PAGE_SIZE)
  const { data, isLoading, error } = useCategoryList(page, size)
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<CategoryResponse | null>(null)

  async function handleUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    await updateCategoryByCode(editTarget.code, { name: String(values.name) })
    toast.success("分类已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["category", "list"] })
  }

  const columns: ColumnDef<CategoryResponse>[] = [
    {
      accessorKey: "code",
      header: "分类编码",
      cell: ({ row }) => <span className="font-mono">{row.original.code}</span>,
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
    {
      id: "actions",
      header: "",
      cell: ({ row }) => (
        <Button
          variant="outline"
          size="sm"
          onClick={(e) => {
            e.stopPropagation()
            setEditTarget(row.original)
          }}
        >
          编辑
        </Button>
      ),
    },
  ]

  const editFields: EditDialogFieldSpec[] = [
    { name: "name", label: "分类名称", required: true },
  ]

  return (
    <Card>
      <CardHeader>
        <CardTitle>类目（{data?.total ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={data?.content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={5}
          pagination={
            data
              ? {
                  page,
                  size,
                  total: data.total,
                  onPageChange: setPage,
                  onSizeChange: (s) => {
                    setSize(s)
                    setPage(0)
                  },
                }
              : undefined
          }
        />
      </CardContent>

      {editTarget && (
        <EditDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑分类 ${editTarget.code}`}
          defaultValues={{ name: editTarget.name }}
          fields={editFields}
          onSubmit={handleUpdate}
          renderField={(f, value, onChange) => (
            <Field
              id={f.name}
              label={f.label}
              required={f.required}
              value={value}
              onChange={onChange}
            />
          )}
        />
      )}
    </Card>
  )
}
