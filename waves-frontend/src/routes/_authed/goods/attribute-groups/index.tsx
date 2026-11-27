import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2PageHeader, B2Table } from "@/features/common/b2"
import {
  AttributeGroupDialog,
  type AttributeGroupItemValue,
} from "@/features/goods/attribute-group-dialog"
import { createAttributeGroup, updateAttributeGroupByCode } from "@/lib/api/goods"
import { useAttributeDefOptions, useAttributeGroupList } from "@/lib/queries/use-goods"
import type { AttributeGroupResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/attribute-groups/")({
  component: AttributeGroupListPage,
})

function AttributeGroupListPage() {
  const { content, pagination, isLoading, error } = useAttributeGroupList()
  const { data: attributeDefs } = useAttributeDefOptions()
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<AttributeGroupResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)

  const attributeOptions = useMemo(
    () => (attributeDefs ?? []).map((a) => ({ value: a.code, label: a.name })),
    [attributeDefs],
  )

  const editItems = useMemo(
    () =>
      editTarget
        ? editTarget.items.map((it) => ({
            attributeCode: it.attributeCode,
            required: it.required,
          }))
        : [],
    [editTarget],
  )

  async function handleCreate(code: string, name: string, items: AttributeGroupItemValue[]) {
    await createAttributeGroup({ groupCode: code.trim(), name: name.trim(), items })
    toast.success("属性组已创建")
    await queryClient.invalidateQueries({ queryKey: ["attr-group"] })
  }

  async function handleUpdate(_code: string, name: string, items: AttributeGroupItemValue[]) {
    if (!editTarget) return
    await updateAttributeGroupByCode(editTarget.groupCode, { name: name.trim(), items })
    toast.success("属性组已更新")
    setEditTarget(null)
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["attr-group"] }),
      queryClient.invalidateQueries({ queryKey: ["spu"] }),
    ])
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="属性组"
        actions={
          <PermissionGate permission="goods:attr:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建属性组
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<AttributeGroupResponse>
        columns={[
          {
            key: "groupCode",
            header: "属性组编码",
            cell: (g) => <span className="font-mono text-xs">{g.groupCode}</span>,
          },
          {
            key: "name",
            header: "名称",
            cell: (g) => <span className="font-medium">{g.name}</span>,
          },
          {
            key: "items",
            header: "属性成员",
            cell: (g) =>
              g.items.length === 0 ? (
                <span className="text-muted-foreground">—</span>
              ) : (
                <div className="flex flex-wrap gap-1">
                  {g.items.map((it) => (
                    <span
                      key={it.attributeCode}
                      className="bg-muted/60 rounded-md border px-1.5 py-0.5 text-xs"
                    >
                      {it.attributeName}
                      {it.required ? "*" : ""}
                    </span>
                  ))}
                </div>
              ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (g) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(g.updatedAt)}</span>
            ),
          },
          {
            key: "actions",
            header: "",
            className: "text-right w-20",
            cell: (g) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  setEditTarget(g)
                }}
              >
                编辑
              </Button>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(g) => g.groupCode}
        emptyText="暂无属性组"
      />

      {editTarget && (
        <AttributeGroupDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑属性组 · ${editTarget.groupCode}`}
          defaultName={editTarget.name}
          defaultItems={editItems}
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
    </div>
  )
}
