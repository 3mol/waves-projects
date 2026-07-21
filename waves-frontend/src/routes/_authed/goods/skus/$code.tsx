import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { updateSkuByCode } from "@/lib/api/goods"
import { useSku, useSpu } from "@/lib/queries/use-goods"
import { SkuTypeLabels } from "@/lib/schemas/common"
import type { AttributeRequest } from "@/lib/schemas/goods"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/skus/$code")({
  component: SkuDetailPage,
})

function SkuDetailPage() {
  const { code } = Route.useParams()
  const { data: sku, isLoading, error } = useSku(code)
  const { data: spu } = useSpu(sku?.spuCode)
  const queryClient = useQueryClient()
  const [editOpen, setEditOpen] = useState(false)

  const editFields = useMemo<EditDialogFieldSpec[]>(() => {
    const base: EditDialogFieldSpec[] = [
      { name: "name", label: "SKU 名称", required: true },
      { name: "price", label: "价格", type: "number", required: true, min: 0, step: "0.01" },
    ]
    for (const attr of sku?.attributes ?? []) {
      base.push({ name: `attr_${attr.code}`, label: `属性：${attr.name}` })
    }
    return base
  }, [sku])

  async function handleUpdate(values: Record<string, unknown>) {
    if (!sku) return
    const attributes: AttributeRequest[] = sku.attributes.map((attr) => ({
      code: attr.code,
      value: String(values[`attr_${attr.code}`] ?? ""),
    }))
    await updateSkuByCode(sku.skuCode, {
      name: String(values.name),
      price: Number(values.price),
      attributes,
    })
    toast.success("SKU 已更新")
    setEditOpen(false)
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  if (isLoading) {
    return (
      <Card>
        <CardContent className="p-6">加载中…</CardContent>
      </Card>
    )
  }

  if (error || !sku) {
    return (
      <Card>
        <CardContent className="p-6 text-destructive">
          加载失败：{error instanceof Error ? error.message : "未知错误"}
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader className="flex-row items-center justify-between space-y-0">
          <CardTitle>SKU 详情：{sku.name}</CardTitle>
          <Button variant="outline" size="sm" onClick={() => setEditOpen(true)}>
            编辑
          </Button>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-2 gap-3 text-sm">
            <InfoRow label="SKU 编码" value={<span className="font-mono">{sku.skuCode}</span>} />
            <InfoRow
              label="所属 SPU"
              value={
                spu ? (
                  <Link
                    to="/goods/spus/$code"
                    params={{ code: spu.spuCode }}
                    className="text-primary hover:underline"
                  >
                    {spu.name}（{spu.spuCode}）
                  </Link>
                ) : (
                  <span className="font-mono">{sku.spuCode}</span>
                )
              }
            />
            <InfoRow label="类型" value={SkuTypeLabels[sku.type] ?? sku.type} />
            <InfoRow
              label="价格"
              value={<span className="font-mono">{formatMoney(sku.price)}</span>}
            />
            <InfoRow label="状态" value={sku.status === 1 ? "启用" : "停用"} />
          </dl>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>变体属性</CardTitle>
        </CardHeader>
        <CardContent>
          {sku.attributes.length === 0 ? (
            <span className="text-muted-foreground text-sm">
              无变体属性。请先在所属 SPU 上绑定属性组或额外属性。
            </span>
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {sku.attributes.map((a) => (
                <Badge key={a.code} variant="outline">
                  {a.name}：{a.value || "—"}
                </Badge>
              ))}
            </div>
          )}
        </CardContent>
      </Card>

      {sku.type === "BUNDLE" && sku.components && sku.components.length > 0 && (
        <Card>
          <CardHeader>
            <CardTitle>组合品组件</CardTitle>
          </CardHeader>
          <CardContent>
            <ul className="space-y-1 text-sm">
              {sku.components.map((c) => (
                <li key={c.componentSkuCode}>
                  <span className="font-mono">{c.componentSkuCode}</span>
                  <span className="text-muted-foreground">
                    （{c.componentSkuName}）× {c.quantity}
                  </span>
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}

      {editOpen && (
        <EditDialog
          open
          onOpenChange={setEditOpen}
          title={`编辑 SKU ${sku.skuCode}`}
          defaultValues={{
            name: sku.name,
            price: String(sku.price),
            ...Object.fromEntries(sku.attributes.map((a) => [`attr_${a.code}`, a.value])),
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
    </div>
  )
}

function InfoRow({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div>
      <dt className="text-muted-foreground text-xs">{label}</dt>
      <dd className="text-sm">{value}</dd>
    </div>
  )
}
