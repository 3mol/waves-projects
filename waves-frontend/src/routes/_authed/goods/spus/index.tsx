import { DataTable } from "@/components/data-table/data-table"
import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { updateSpuByCode } from "@/lib/api/goods"
import { useSpuList } from "@/lib/queries/use-goods"
import type { SpuResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/spus/")({
  component: SpuListPage,
})

const editFields: EditDialogFieldSpec[] = [
  { name: "name", label: "产品名称", required: true },
  { name: "description", label: "描述" },
  { name: "categoryCode", label: "分类编码", required: true },
  { name: "brand", label: "品牌", required: true },
  { name: "images", label: "图片（逗号分隔）" },
]

function SpuListPage() {
  const { content, total, pagination, isLoading, error } = useSpuList()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [editTarget, setEditTarget] = useState<SpuResponse | null>(null)

  async function handleUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    await updateSpuByCode(editTarget.spuCode, {
      name: String(values.name),
      description: String(values.description ?? ""),
      categoryCode: String(values.categoryCode),
      brand: String(values.brand),
      images: String(values.images ?? ""),
      attributeGroupCodes: editTarget.attributeGroupCodes,
      extraAttributeCodes: editTarget.extraAttributeCodes,
    })
    toast.success("SPU 已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["spu"] })
  }

  const columns: ColumnDef<SpuResponse>[] = [
    {
      accessorKey: "spuCode",
      header: "SPU 编码",
      cell: ({ row }) => <span className="font-mono">{row.original.spuCode}</span>,
    },
    {
      accessorKey: "name",
      header: "产品名称",
    },
    {
      accessorKey: "categoryName",
      header: "分类",
      cell: ({ row }) => row.original.categoryName || "—",
    },
    {
      accessorKey: "brand",
      header: "品牌",
    },
    {
      id: "attributes",
      header: "已解析属性",
      cell: ({ row }) =>
        row.original.resolvedAttributes.length === 0 ? (
          "—"
        ) : (
          <div className="flex flex-wrap gap-1">
            {row.original.resolvedAttributes.map((a) => (
              <Badge key={a.code} variant="outline" className="text-xs">
                {a.name}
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
        <CardTitle>SPU（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={7}
          pagination={pagination}
          onRowClick={(row) =>
            navigate({
              to: "/goods/spus/$code",
              params: { code: row.spuCode },
            })
          }
        />
      </CardContent>

      {editTarget && (
        <EditDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑 SPU ${editTarget.spuCode}`}
          defaultValues={{
            name: editTarget.name,
            description: editTarget.description,
            categoryCode: editTarget.categoryCode,
            brand: editTarget.brand,
            images: editTarget.images,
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
