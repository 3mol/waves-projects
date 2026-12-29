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
import { AssetUploadPicker } from "@/features/base/asset-upload-picker"
import { ApiError } from "@/lib/api/client"
import { joinImageUrlList, splitImageUrlList } from "@/lib/schemas/asset"
import { ImagePlusIcon, XIcon } from "lucide-react"
import { useEffect, useState } from "react"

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
  const [pickerOpen, setPickerOpen] = useState(false)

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
          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">图片（逗号分隔 URL）</span>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-7 gap-1 px-2.5 text-xs"
                onClick={() => setPickerOpen(true)}
              >
                <ImagePlusIcon className="size-3.5" />
                上传 / 素材库选图
              </Button>
            </div>
            <Field
              id="images"
              label=""
              value={values.images}
              onChange={(v) => update("images", v)}
            />
            {splitImageUrlList(values.images).length > 0 && (
              <div className="flex flex-wrap gap-2">
                {splitImageUrlList(values.images).map((url) => (
                  <div
                    key={url}
                    className="group relative size-16 overflow-hidden rounded-md border"
                  >
                    <img src={url} alt="" className="size-full object-cover" />
                    <button
                      type="button"
                      title="移除"
                      onClick={() =>
                        update(
                          "images",
                          joinImageUrlList(
                            splitImageUrlList(values.images).filter((item) => item !== url),
                          ),
                        )
                      }
                      className="bg-background/90 text-foreground absolute top-0.5 right-0.5 rounded-full p-0.5 opacity-80 hover:opacity-100"
                    >
                      <XIcon className="size-3" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>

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
      <AssetUploadPicker
        open={pickerOpen}
        onOpenChange={setPickerOpen}
        assetType="IMAGE"
        bizScope="GOODS"
        multiple
        onSelect={(urls) => {
          const existing = splitImageUrlList(values.images)
          const merged = [...existing, ...urls.filter((u) => !existing.includes(u))]
          update("images", joinImageUrlList(merged))
        }}
      />
    </Dialog>
  )
}
