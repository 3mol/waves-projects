import { DataTable } from "@/components/data-table/data-table"
import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { updateAttributeGroupByCode } from "@/lib/api/goods"
import { useAttributeGroupList } from "@/lib/queries/use-goods"
import type { AttributeGroupResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/attribute-groups/")({
  component: AttributeGroupListPage,
})

const editFields: EditDialogFieldSpec[] = [
  { name: "name", label: "属性组名称", required: true },
  {
    name: "items",
    label: "属性成员（格式：code:required, code2:optional）",
  },
]

function AttributeGroupListPage() {
  const { content, total, pagination, isLoading, error } = useAttributeGroupList()
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<AttributeGroupResponse | null>(null)

  async function handleUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    const raw = String(values.items ?? "")
    const items = raw
      .split(",")
      .map((s) => s.trim())
      .filter(Boolean)
      .map((entry) => {
        const [code, flag] = entry.split(":").map((s) => s.trim())
        return {
          attributeCode: code,
          required: flag !== "optional",
        }
      })
    await updateAttributeGroupByCode(editTarget.groupCode, {
      name: String(values.name),
      items,
    })
    toast.success("属性组已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["attr-group"] })
  }

  const columns: ColumnDef<AttributeGroupResponse>[] = [
    {
      accessorKey: "groupCode",
      header: "属性组编码",
      cell: ({ row }) => <span className="font-mono">{row.original.groupCode}</span>,
    },
    {
      accessorKey: "name",
      header: "名称",
    },
    {
      id: "items",
      header: "属性成员",
      cell: ({ row }) =>
        row.original.items.length === 0 ? (
          "—"
        ) : (
          <div className="flex flex-wrap gap-1">
            {row.original.items.map((it) => (
              <Badge key={it.attributeCode} variant="outline" className="text-xs">
                {it.attributeName}
                {it.required ? "*" : ""}
              </Badge>
            ))}
          </div>
        ),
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
      <CardHeader>
        <CardTitle>属性组（{total} 条）</CardTitle>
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
          title={`编辑属性组 ${editTarget.groupCode}`}
          defaultValues={{
            name: editTarget.name,
            items: editTarget.items
              .map((it) => `${it.attributeCode}:${it.required ? "required" : "optional"}`)
              .join(", "),
          }}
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
