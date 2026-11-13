import { DataTable } from "@/components/data-table/data-table"
import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { createAttributeDef, updateAttributeDefByCode } from "@/lib/api/goods"
import { useAttributeDefList } from "@/lib/queries/use-goods"
import { AttributeValueTypeLabels } from "@/lib/schemas/common"
import type { AttributeDefResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/attribute-defs/")({
  component: AttributeDefListPage,
})

const valueTypeOptions: ComboboxOption[] = (["TEXT", "NUMBER", "ENUM"] as const).map((v) => ({
  value: v,
  label: AttributeValueTypeLabels[v],
}))

const baseFields: EditDialogFieldSpec[] = [
  { name: "name", label: "属性名称", required: true },
  { name: "valueType", label: "值类型" },
  { name: "unit", label: "单位" },
  { name: "options", label: "枚举选项（逗号分隔）" },
]

const createFields: EditDialogFieldSpec[] = [
  { name: "code", label: "属性编码", required: true },
  ...baseFields,
]

function AttributeDefListPage() {
  const { content, total, pagination, isLoading, error } = useAttributeDefList()
  const queryClient = useQueryClient()
  const [editTarget, setEditTarget] = useState<AttributeDefResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)

  async function commitCreate(values: Record<string, unknown>) {
    const rawOptions = String(values.options ?? "")
    const options =
      rawOptions === ""
        ? []
        : rawOptions
            .split(",")
            .map((s) => s.trim())
            .filter(Boolean)
    await createAttributeDef({
      code: String(values.code),
      name: String(values.name),
      valueType: (values.valueType || "TEXT") as "TEXT" | "NUMBER" | "ENUM",
      unit: String(values.unit ?? ""),
      options,
    })
    toast.success("属性已创建")
    setCreateOpen(false)
    await queryClient.invalidateQueries({ queryKey: ["attr-def"] })
  }

  async function commitUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    const rawOptions = String(values.options ?? "")
    const options =
      rawOptions === ""
        ? []
        : rawOptions
            .split(",")
            .map((s) => s.trim())
            .filter(Boolean)
    await updateAttributeDefByCode(editTarget.code, {
      name: String(values.name),
      valueType: (values.valueType || "TEXT") as "TEXT" | "NUMBER" | "ENUM",
      unit: String(values.unit ?? ""),
      options,
    })
    toast.success("属性已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["attr-def"] })
  }

  const columns: ColumnDef<AttributeDefResponse>[] = [
    {
      accessorKey: "code",
      header: "属性编码",
      cell: ({ row }) => <span className="font-mono">{row.original.code}</span>,
    },
    {
      accessorKey: "name",
      header: "名称",
    },
    {
      accessorKey: "valueType",
      header: "值类型",
      cell: ({ row }) => AttributeValueTypeLabels[row.original.valueType] ?? row.original.valueType,
    },
    {
      accessorKey: "unit",
      header: "单位",
      cell: ({ row }) => row.original.unit || "—",
    },
    {
      id: "options",
      header: "枚举选项",
      cell: ({ row }) =>
        row.original.options.length === 0 ? (
          "—"
        ) : (
          <div className="flex flex-wrap gap-1">
            {row.original.options.map((o) => (
              <Badge key={o} variant="outline" className="text-xs">
                {o}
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

  function renderField(f: EditDialogFieldSpec, value: string, onChange: (v: string) => void) {
    if (f.name === "valueType") {
      return (
        <div className="space-y-1.5">
          {/* biome-ignore lint/a11y/noLabelWithoutControl: Combobox 是按钮+弹层而非表单控件，无法用 htmlFor 关联 */}
          <label className="text-sm font-medium">{f.label}</label>
          <Combobox
            options={valueTypeOptions}
            value={value || "TEXT"}
            onChange={onChange}
            placeholder="选择值类型"
          />
        </div>
      )
    }
    return (
      <Field id={f.name} label={f.label} required={f.required} value={value} onChange={onChange} />
    )
  }

  return (
    <Card>
      <CardHeader className="flex-row items-center justify-between space-y-0">
        <CardTitle>属性定义（{total} 条）</CardTitle>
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
          skeletonCols={7}
          pagination={pagination}
        />
      </CardContent>

      {editTarget && (
        <EditDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑属性 ${editTarget.code}`}
          defaultValues={{
            name: editTarget.name,
            valueType: editTarget.valueType,
            unit: editTarget.unit,
            options: editTarget.options.join(","),
          }}
          fields={baseFields}
          onSubmit={commitUpdate}
          renderField={renderField}
        />
      )}

      {createOpen && (
        <EditDialog
          open
          onOpenChange={setCreateOpen}
          title="新建属性"
          defaultValues={{
            code: "",
            name: "",
            valueType: "TEXT",
            unit: "",
            options: "",
          }}
          fields={createFields}
          onSubmit={commitCreate}
          submitLabel="创建"
          renderField={renderField}
        />
      )}
    </Card>
  )
}
