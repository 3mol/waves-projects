import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import { AssetUploadPicker } from "@/features/base/asset-upload-picker"
import { joinImageUrlList, splitImageUrlList } from "@/lib/schemas/asset"
import { ImageOffIcon, ImagePlusIcon, XIcon } from "lucide-react"
import { useState } from "react"
import { GoodsImageLightbox, resolveDisplayAssetUrl } from "./goods-image-gallery"

export function GoodsImageField({
  id = "images",
  label = "图片（逗号分隔 URL）",
  value,
  onChange,
}: {
  id?: string
  label?: string
  value: string
  onChange: (next: string) => void
}) {
  const [pickerOpen, setPickerOpen] = useState(false)
  const [brokenMap, setBrokenMap] = useState<Record<string, boolean>>({})
  const [previewIdx, setPreviewIdx] = useState<number | null>(null)
  const urls = Array.from(new Set(splitImageUrlList(value)))

  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between">
        <span className="text-sm font-medium">{label}</span>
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
      <Field id={id} label="" value={value} onChange={onChange} />
      {urls.length > 0 && (
        <div className="flex flex-wrap gap-2">
          {urls.map((rawUrl, idx) => {
            const url = resolveDisplayAssetUrl(rawUrl)
            const broken = Boolean(brokenMap[rawUrl])
            return (
              <div
                key={rawUrl}
                className="group bg-muted/30 relative size-16 overflow-hidden rounded-md border"
              >
                <button
                  type="button"
                  onClick={() => setPreviewIdx(idx)}
                  className="flex size-full items-center justify-center"
                  title="点击查看大图"
                >
                  {broken ? (
                    <ImageOffIcon className="text-muted-foreground size-5" />
                  ) : (
                    <img
                      src={url}
                      alt=""
                      className="size-full object-cover"
                      onError={() => setBrokenMap((prev) => ({ ...prev, [rawUrl]: true }))}
                    />
                  )}
                </button>
                {idx === 0 && (
                  <span className="bg-primary text-primary-foreground pointer-events-none absolute top-0.5 left-0.5 rounded px-1 text-[9px] leading-tight">
                    主
                  </span>
                )}
                <button
                  type="button"
                  title="移除"
                  onClick={() => onChange(joinImageUrlList(urls.filter((_, i) => i !== idx)))}
                  className="bg-background/90 text-foreground absolute top-0.5 right-0.5 rounded-full p-0.5 opacity-80 hover:opacity-100"
                >
                  <XIcon className="size-3" />
                </button>
              </div>
            )
          })}
        </div>
      )}
      <AssetUploadPicker
        open={pickerOpen}
        onOpenChange={setPickerOpen}
        assetType="IMAGE"
        bizScope="GOODS"
        multiple
        onSelect={(selectedUrls) => {
          const existing = splitImageUrlList(value)
          const merged = [...existing, ...selectedUrls.filter((u) => !existing.includes(u))]
          onChange(joinImageUrlList(merged))
        }}
      />
      <GoodsImageLightbox
        urls={urls}
        index={previewIdx}
        onIndexChange={setPreviewIdx}
        onClose={() => setPreviewIdx(null)}
      />
    </div>
  )
}
