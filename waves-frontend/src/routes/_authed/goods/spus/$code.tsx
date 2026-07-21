import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog, type EditDialogFieldSpec } from "@/features/common/edit-dialog"
import { updateSpuByCode } from "@/lib/api/goods"
import { useAttributeGroupList, useSpu } from "@/lib/queries/use-goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/spus/$code")({
  component: SpuDetailPage,
})

const editFields: EditDialogFieldSpec[] = [
  { name: "name", label: "产品名称", required: true },
  { name: "description", label: "描述" },
  { name: "categoryCode", label: "分类编码", required: true },
  { name: "brand", label: "品牌", required: true },
  { name: "images", label: "图片（逗号分隔）" },
  { name: "attributeGroupCodes", label: "属性组编码（逗号分隔）" },
  { name: "extraAttributeCodes", label: "额外属性编码（逗号分隔）" },
]

function SpuDetailPage() {
  const { code } = Route.useParams()
  const { data: spu, isLoading, error } = useSpu(code)
  const { content: attributeGroups } = useAttributeGroupList()
  const queryClient = useQueryClient()
  const [editOpen, setEditOpen] = useState(false)

  async function handleUpdate(values: Record<string, unknown>) {
    if (!spu) return
    const splitCodes = (raw: unknown) =>
      String(raw ?? "")
        .split(",")
        .map((s) => s.trim())
        .filter(Boolean)
    await updateSpuByCode(spu.spuCode, {
      name: String(values.name),
      description: String(values.description ?? ""),
      categoryCode: String(values.categoryCode),
      brand: String(values.brand),
      images: String(values.images ?? ""),
      attributeGroupCodes: splitCodes(values.attributeGroupCodes),
      extraAttributeCodes: splitCodes(values.extraAttributeCodes),
    })
    toast.success("SPU 已更新")
    setEditOpen(false)
    await queryClient.invalidateQueries({ queryKey: ["spu"] })
  }

  if (isLoading) {
    return (
      <Card>
        <CardContent className="p-6">加载中…</CardContent>
      </Card>
    )
  }

  if (error || !spu) {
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
          <CardTitle>SPU 详情：{spu.name}</CardTitle>
          <Button variant="outline" size="sm" onClick={() => setEditOpen(true)}>
            编辑
          </Button>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-2 gap-3 text-sm">
            <InfoRow label="SPU 编码" value={<span className="font-mono">{spu.spuCode}</span>} />
            <InfoRow label="分类" value={`${spu.categoryName} (${spu.categoryCode})`} />
            <InfoRow label="品牌" value={spu.brand} />
            <InfoRow label="状态" value={spu.status === 1 ? "启用" : "停用"} />
            <InfoRow label="创建时间" value={formatDateTime(spu.createdAt)} />
            <InfoRow label="更新时间" value={formatDateTime(spu.updatedAt)} />
          </dl>
          {spu.description && (
            <div className="mt-3 text-sm">
              <span className="text-muted-foreground">描述：</span>
              {spu.description}
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>属性绑定</CardTitle>
        </CardHeader>
        <CardContent className="space-y-3">
          <div>
            <div className="text-muted-foreground mb-1.5 text-xs">属性组</div>
            {spu.attributeGroupCodes.length === 0 ? (
              <span className="text-muted-foreground text-sm">未绑定属性组</span>
            ) : (
              <div className="flex flex-wrap gap-1.5">
                {spu.attributeGroupCodes.map((c) => {
                  const g = attributeGroups?.find((it) => it.groupCode === c)
                  return (
                    <Badge key={c} variant="outline">
                      {g?.name ?? c}
                    </Badge>
                  )
                })}
              </div>
            )}
          </div>
          <div>
            <div className="text-muted-foreground mb-1.5 text-xs">额外属性</div>
            {spu.extraAttributeCodes.length === 0 ? (
              <span className="text-muted-foreground text-sm">未绑定额外属性</span>
            ) : (
              <div className="flex flex-wrap gap-1.5">
                {spu.extraAttributeCodes.map((c) => (
                  <Badge key={c} variant="outline">
                    {c}
                  </Badge>
                ))}
              </div>
            )}
          </div>
          <div>
            <div className="text-muted-foreground mb-1.5 text-xs">
              解析后的属性（用于 SKU 变体）
            </div>
            {spu.resolvedAttributes.length === 0 ? (
              <span className="text-muted-foreground text-sm">无</span>
            ) : (
              <div className="flex flex-wrap gap-1.5">
                {spu.resolvedAttributes.map((a) => (
                  <Badge key={a.code} variant="secondary">
                    {a.name}
                    {a.required ? "*" : ""}
                  </Badge>
                ))}
              </div>
            )}
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>相关 SKU</CardTitle>
        </CardHeader>
        <CardContent>
          <Link to="/goods/skus" className="text-primary text-sm hover:underline">
            查看全部 SKU →
          </Link>
        </CardContent>
      </Card>

      {editOpen && (
        <EditDialog
          open
          onOpenChange={setEditOpen}
          title={`编辑 SPU ${spu.spuCode}`}
          defaultValues={{
            name: spu.name,
            description: spu.description,
            categoryCode: spu.categoryCode,
            brand: spu.brand,
            images: spu.images,
            attributeGroupCodes: spu.attributeGroupCodes.join(", "),
            extraAttributeCodes: spu.extraAttributeCodes.join(", "),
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
