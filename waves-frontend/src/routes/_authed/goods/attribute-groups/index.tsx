import { DataTable } from "@/components/data-table/data-table"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  AttributeGroupDialog,
  type AttributeGroupItemValue,
} from "@/features/goods/attribute-group-dialog"
import { createAttributeGroup, updateAttributeGroupByCode } from "@/lib/api/goods"
import { useAttributeDefList, useAttributeGroupList } from "@/lib/queries/use-goods"
import type { AttributeGroupResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/attribute-groups/")({
  component: AttributeGroupListPage,
})

function AttributeGroupListPage() {
  const { content, total, pagination, isLoading, error } = useAttributeGroupList()
  const { content: attributeDefs } = useAttributeDefList()
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<AttributeGroupResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)

  const attributeOptions = useMemo(
    () => (attributeDefs ?? []).map((a) => ({ value: a.code, label: a.name })),
    [attributeDefs],
  )

  async function handleCreate(code: string, name: string, items: AttributeGroupItemValue[]) {
    await createAttributeGroup({ groupCode: code, name, items })
    toast.success("属性组已创建")
    await queryClient.invalidateQueries({ queryKey: ["attr-group"] })
  }

  async function handleUpdate(_code: string, name: string, items: AttributeGroupItemValue[]) {
    if (!editTarget) return
    await updateAttributeGroupByCode(editTarget.groupCode, { name, items })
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
      <CardHeader className="flex-row items-center justify-between space-y-0">
        <CardTitle>属性组（{total} 条）</CardTitle>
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
        <AttributeGroupDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑属性组 ${editTarget.groupCode}`}
          defaultName={editTarget.name}
          defaultItems={editTarget.items.map((it) => ({
            attributeCode: it.attributeCode,
            required: it.required,
          }))}
          attributeOptions={attributeOptions}
          onSubmit={handleUpdate}
        />
      )}

      {createOpen && (
        <AttributeGroupDialog
          open
          onOpenChange={setCreateOpen}
          title="新建属性组"
          showCode
          defaultName=""
          defaultItems={[]}
          attributeOptions={attributeOptions}
          onSubmit={handleCreate}
          submitLabel="创建"
        />
      )}
    </Card>
  )
}
