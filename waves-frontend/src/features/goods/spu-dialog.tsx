import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { MultiCombobox } from "@/components/form/multi-combobox"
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
import { useEffect, useState } from "react"
import { GoodsImageField } from "./goods-image-field"

interface SpuDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  categoryOptions: ComboboxOption[]
  attributeGroupOptions: ComboboxOption[]
  attributeDefOptions: ComboboxOption[]
  defaultValues?: {
    spuCode?: string
    name?: string
    description?: string
    categoryCode?: string
    brand?: string
    images?: string
    attributeGroupCodes?: string[]
    extraAttributeCodes?: string[]
  }
  lockCode?: boolean
  onSubmit: (values: {
    spuCode: string
    name: string
    description: string
    categoryCode: string
    brand: string
    images: string
    attributeGroupCodes: string[]
    extraAttributeCodes: string[]
  }) => Promise<void>
  submitLabel?: string
}

const EMPTY = {
  spuCode: "",
  name: "",
  description: "",
  categoryCode: "",
  brand: "",
  images: "",
  attributeGroupCodes: [] as string[],
  extraAttributeCodes: [] as string[],
}

export function SpuDialog({
  open,
  onOpenChange,
  title,
  description,
  categoryOptions,
  attributeGroupOptions,
  attributeDefOptions,
  defaultValues,
  lockCode,
  onSubmit,
  submitLabel = "保存",
}: SpuDialogProps) {
  const [values, setValues] = useState(EMPTY)
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setValues({ ...EMPTY, ...defaultValues })
      setSubmitError(null)
    }
  }, [open, defaultValues])

  function update<K extends keyof typeof values>(key: K, val: (typeof values)[K]) {
    setValues((prev) => ({ ...prev, [key]: val }))
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSubmitError(null)
    try {
      await onSubmit({
        ...values,
        spuCode: values.spuCode.trim(),
        name: values.name.trim(),
        description: values.description.trim(),
        brand: values.brand.trim(),
        images: values.images.trim(),
      })
      onOpenChange(false)
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  const valid = Boolean(
    values.spuCode.trim() && values.name.trim() && values.categoryCode && values.brand.trim(),
  )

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
              id="spuCode"
              label="SPU 编码"
              required
              value={values.spuCode}
              onChange={(v) => update("spuCode", v)}
              disabled={lockCode}
            />
            <Field
              id="name"
              label="产品名称"
              required
              value={values.name}
              onChange={(v) => update("name", v)}
            />
          </div>

          <Field
            id="brand"
            label="品牌"
            required
            value={values.brand}
            onChange={(v) => update("brand", v)}
          />

          <div className="space-y-1.5">
            <span className="text-sm font-medium">分类 *</span>
            <Combobox
              options={categoryOptions}
              value={values.categoryCode}
              onChange={(v) => update("categoryCode", v)}
              placeholder="选择分类"
              emptyText="无分类（请先在「类目」创建）"
            />
          </div>

          <Field
            id="description"
            label="描述"
            value={values.description}
            onChange={(v) => update("description", v)}
          />
          <GoodsImageField
            id="images"
            label="图片（逗号分隔 URL）"
            value={values.images}
            onChange={(v) => update("images", v)}
          />

          <div className="space-y-1.5">
            <span className="text-sm font-medium">属性组</span>
            <MultiCombobox
              options={attributeGroupOptions}
              value={values.attributeGroupCodes}
              onChange={(v) => update("attributeGroupCodes", v)}
              placeholder="选择属性组"
              emptyText="无属性组（请先在「属性组」创建）"
            />
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">额外属性</span>
            <MultiCombobox
              options={attributeDefOptions}
              value={values.extraAttributeCodes}
              onChange={(v) => update("extraAttributeCodes", v)}
              placeholder="选择额外属性"
              emptyText="无属性（请先在「属性定义」创建）"
            />
          </div>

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
