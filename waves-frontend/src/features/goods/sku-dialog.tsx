import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { ApiError } from "@/lib/api/client"
import { useSpu } from "@/lib/queries/use-goods"
import { AttributeValueTypeLabels } from "@/lib/schemas/common"
import { useEffect, useState } from "react"
import { GoodsImageField } from "./goods-image-field"

interface SkuDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  spuOptions: ComboboxOption[]
  defaultSpuCode?: string
  lockSpu?: boolean
  lockCode?: boolean
  onSubmit: (values: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
    images: string
  }) => Promise<void>
  submitLabel?: string
  defaultValues?: {
    skuCode?: string
    name?: string
    price?: string
    attributes?: { code: string; value: string }[]
    images?: string
  }
}

export function SkuDialog({
  open,
  onOpenChange,
  title,
  description,
  spuOptions,
  defaultSpuCode,
  lockSpu,
  lockCode,
  onSubmit,
  submitLabel = "保存",
  defaultValues,
}: SkuDialogProps) {
  const [spuCode, setSpuCode] = useState("")
  const [skuCode, setSkuCode] = useState("")
  const [name, setName] = useState("")
  const [price, setPrice] = useState("")
  const [images, setImages] = useState("")
  const [attrValues, setAttrValues] = useState<Record<string, string>>({})
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  const { data: spu, isLoading: spuLoading } = useSpu(spuCode || undefined)

  useEffect(() => {
    if (open) {
      setSpuCode(defaultSpuCode ?? "")
      setSkuCode(defaultValues?.skuCode ?? "")
      setName(defaultValues?.name ?? "")
      setPrice(defaultValues?.price ?? "")
      setImages(defaultValues?.images ?? "")
      setAttrValues(
        Object.fromEntries((defaultValues?.attributes ?? []).map((a) => [a.code, a.value])),
      )
      setSubmitError(null)
    }
  }, [open, defaultSpuCode, defaultValues])

  const parsedPrice = Number(price)
  const priceValid = price.trim() !== "" && Number.isFinite(parsedPrice) && parsedPrice >= 0
  const valid = Boolean(spuCode && skuCode.trim() && name.trim() && priceValid && !spuLoading)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      const attributes = (spu?.resolvedAttributes ?? []).map((a) => ({
        code: a.code,
        value: attrValues[a.code] ?? "",
      }))
      await onSubmit({
        spuCode,
        skuCode: skuCode.trim(),
        name: name.trim(),
        price: parsedPrice,
        attributes,
        images: images.trim(),
      })
      onOpenChange(false)
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-2xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          {description && <DialogDescription>{description}</DialogDescription>}
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <Field
              id="skuCode"
              label="SKU 编码"
              required
              disabled={lockCode}
              value={skuCode}
              onChange={setSkuCode}
            />
            <Field id="name" label="SKU 名称" required value={name} onChange={setName} />
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">所属 SPU *</span>
            <Combobox
              options={spuOptions}
              value={spuCode}
              onChange={setSpuCode}
              placeholder="选择 SPU"
              emptyText="无 SPU（请先创建）"
              disabled={lockSpu}
            />
          </div>

          <Field
            id="price"
            label="价格"
            type="number"
            required
            min={0}
            step="0.01"
            value={price}
            onChange={setPrice}
          />

          <GoodsImageField
            id="sku-images"
            label="SKU 图片（可填多个，逗号分隔 URL）"
            value={images}
            onChange={setImages}
          />

          {spuCode && spuLoading && (
            <p className="text-muted-foreground text-xs">正在加载 SPU 属性配置…</p>
          )}

          {spu && spu.resolvedAttributes.length > 0 && (
            <div className="space-y-2">
              <div className="text-sm font-medium">变体属性（来自 SPU 解析）</div>
              <div className="space-y-2 rounded-md border p-3">
                {spu.resolvedAttributes.map((a) => (
                  <div key={a.code} className="space-y-1">
                    <span className="text-xs">
                      {a.name}
                      <span className="text-muted-foreground">
                        （{AttributeValueTypeLabels[a.valueType]}
                        {a.unit ? ` · ${a.unit}` : ""}）
                      </span>
                      {a.required && <span className="text-destructive">*</span>}
                    </span>
                    {a.valueType === "ENUM" && a.options.length > 0 ? (
                      <Combobox
                        options={a.options.map((o) => ({ value: o, label: o }))}
                        value={attrValues[a.code] ?? ""}
                        onChange={(v) => setAttrValues((prev) => ({ ...prev, [a.code]: v }))}
                        placeholder="选择枚举值"
                      />
                    ) : (
                      <Field
                        id={`attr_${a.code}`}
                        label=""
                        value={attrValues[a.code] ?? ""}
                        onChange={(v) => setAttrValues((prev) => ({ ...prev, [a.code]: v }))}
                        type={a.valueType === "NUMBER" ? "number" : "text"}
                      />
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}

          {spu && spu.resolvedAttributes.length === 0 && (
            <p className="text-muted-foreground text-sm">
              该 SPU 未绑定任何属性，无法填写变体属性。请先在 SPU 上绑定属性组或额外属性。
            </p>
          )}

          {submitError && <p className="text-destructive text-sm">{submitError}</p>}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button type="submit" disabled={submitting || !valid}>
              {submitting ? "保存中…" : submitLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
