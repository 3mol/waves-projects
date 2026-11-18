import { DataTable } from "@/components/data-table/data-table"
import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { SkuDialog } from "@/features/goods/sku-dialog"
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { createSingleSku, updateSkuByCode } from "@/lib/api/goods"
import { useSkuList, useSpuList } from "@/lib/queries/use-goods"
import { SkuTypeLabels } from "@/lib/schemas/common"
import type { SkuResponse } from "@/lib/schemas/goods"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { DownloadIcon, UploadIcon } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/skus/")({
  component: SkuListPage,
})

const editFields: EditDialogFieldSpec[] = [
  { name: "name", label: "SKU 名称", required: true },
  { name: "price", label: "价格", type: "number", required: true, min: 0, step: "0.01" },
]

function SkuListPage() {
  const { content, total, pagination, isLoading, error } = useSkuList()
  const { content: spus } = useSpuList()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [editTarget, setEditTarget] = useState<SkuResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)
  const [importOpen, setImportOpen] = useState(false)
  const [exportOpen, setExportOpen] = useState(false)

  const spuOptions = useMemo(
    () => (spus ?? []).map((s) => ({ value: s.spuCode, label: s.name })),
    [spus],
  )

  async function handleUpdate(values: Record<string, unknown>) {
    if (!editTarget) return
    await updateSkuByCode(editTarget.skuCode, {
      name: String(values.name),
      price: Number(values.price),
      attributes: editTarget.attributes.map((a) => ({ code: a.code, value: a.value })),
    })
    toast.success("SKU 已更新")
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  async function handleCreate(v: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
  }) {
    await createSingleSku(v)
    toast.success("SKU 已创建")
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  const columns: ColumnDef<SkuResponse>[] = [
    {
      accessorKey: "skuCode",
      header: "SKU 编码",
      cell: ({ row }) => <span className="font-mono">{row.original.skuCode}</span>,
    },
    {
      accessorKey: "spuCode",
      header: "所属 SPU",
      cell: ({ row }) => <span className="font-mono">{row.original.spuCode}</span>,
    },
    {
      accessorKey: "name",
      header: "名称",
    },
    {
      accessorKey: "type",
      header: "类型",
      cell: ({ row }) => SkuTypeLabels[row.original.type] ?? row.original.type,
    },
    {
      accessorKey: "price",
      header: "价格",
      cell: ({ row }) => <span className="font-mono">{formatMoney(row.original.price)}</span>,
    },
    {
      id: "attributes",
      header: "变体属性",
      cell: ({ row }) =>
        row.original.attributes.length === 0 ? (
          "—"
        ) : (
          <div className="flex flex-wrap gap-1">
            {row.original.attributes.map((a) => (
              <Badge key={a.code} variant="outline" className="text-xs">
                {a.name}：{a.value}
              </Badge>
            ))}
          </div>
        ),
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
        <CardTitle>SKU（{total} 条）</CardTitle>
        <div className="flex items-center gap-2">
          <Button size="sm" variant="outline" onClick={() => setImportOpen(true)}>
            <UploadIcon className="size-4" /> 导入
          </Button>
          <Button size="sm" variant="outline" onClick={() => setExportOpen(true)}>
            <DownloadIcon className="size-4" /> 导出
          </Button>
          <Button size="sm" onClick={() => setCreateOpen(true)}>
            新建
          </Button>
        </div>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={8}
          pagination={pagination}
          onRowClick={(row) =>
            navigate({
              to: "/goods/skus/$code",
              params: { code: row.skuCode },
            })
          }
        />
      </CardContent>

      {editTarget && (
        <EditDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑 SKU ${editTarget.skuCode}`}
          defaultValues={{
            name: editTarget.name,
            price: String(editTarget.price),
          }}
          fields={editFields}
          onSubmit={handleUpdate}
          renderField={(f, value, onChange) => (
            <Field
              id={f.name}
              label={f.label}
              required={f.required}
              type={f.type}
              min={f.min}
              step={f.step}
              value={value}
              onChange={onChange}
            />
          )}
        />
      )}

      {createOpen && (
        <SkuDialog
          open
          onOpenChange={setCreateOpen}
          title="新建 SKU"
          spuOptions={spuOptions}
          onSubmit={handleCreate}
          submitLabel="创建"
        />
      )}

      {importOpen && (
        <ImportDialog open onOpenChange={setImportOpen} defaultType="importer.goods.sku" />
      )}
      {exportOpen && (
        <ExportDialog open onOpenChange={setExportOpen} defaultType="importer.goods.sku" />
      )}
    </Card>
  )
}
