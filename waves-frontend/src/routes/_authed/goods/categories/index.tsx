import { DataTable } from "@/components/data-table/data-table"
import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { createCategory, updateCategoryByCode } from "@/lib/api/goods"
import { useCategoryList } from "@/lib/queries/use-goods"
import type { CategoryResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/categories/")({
  component: CategoryListPage,
})

const editFields: EditDialogFieldSpec[] = [{ name: "name", label: "分类名称", required: true }]

const createFields: EditDialogFieldSpec[] = [
  { name: "code", label: "分类编码", required: true },
  { name: "name", label: "分类名称", required: true },
]

function CategoryListPage() {
  const { content, total, pagination, isLoading, error } = useCategoryList()
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<CategoryResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)

  async function handleUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    await updateCategoryByCode(editTarget.code, { name: String(values.name) })
    toast.success("分类已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["category"] })
  }

  async function handleCreate(values: Record<string, unknown>) {
    await createCategory({
      code: String(values.code),
      name: String(values.name),
    })
    toast.success("分类已创建")
    setCreateOpen(false)
    await queryClient.invalidateQueries({ queryKey: ["category"] })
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

  return (
    <Card>
      <CardHeader className="flex-row items-center justify-between space-y-0">
        <CardTitle>类目（{total} 条）</CardTitle>
        <Button size="sm" onClick={() => setCreateOpen(true)}>
          新建
        </Button>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={5}
          pagination={pagination}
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

      {createOpen && (
        <EditDialog
          open
          onOpenChange={setCreateOpen}
          title="新建分类"
          defaultValues={{ code: "", name: "" }}
          fields={createFields}
          onSubmit={handleCreate}
          submitLabel="创建"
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
