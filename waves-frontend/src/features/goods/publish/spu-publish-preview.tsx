import { Button } from "@/components/ui/button"
import type { PublishOptionDto, PublishVariantDto } from "@/lib/schemas/spu-publish"
import { cn } from "@/lib/utils"
import { ImageOffIcon, MonitorIcon, SmartphoneIcon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { getVariantPrice } from "./publish-utils"

interface SpuPublishPreviewProps {
  title: string
  subtitle: string
  description: string
  imageUrls: string[]
  thumbnailUrl: string | null
  options: PublishOptionDto[]
  variants: PublishVariantDto[]
  currencies: string[]
  sellableStockBySku: Record<string, number>
}

export function SpuPublishPreview({
  title,
  subtitle,
  description,
  imageUrls,
  thumbnailUrl,
  options,
  variants,
  currencies,
  sellableStockBySku,
}: SpuPublishPreviewProps) {
  const [viewport, setViewport] = useState<"desktop" | "mobile">("desktop")
  const [currency, setCurrency] = useState<string>(currencies[0] ?? "USD")
  const [activeImage, setActiveImage] = useState<string>(thumbnailUrl || imageUrls[0] || "")
  const [brokenImages, setBrokenImages] = useState<Record<string, boolean>>({})
  const [selectedOptions, setSelectedOptions] = useState<Record<string, string>>({})

  const selectedVariants = useMemo(() => variants.filter((v) => v.selected), [variants])
  const validOptions = useMemo(
    () =>
      options
        .map((o) => ({
          title: o.title.trim(),
          values: o.values.map((v) => v.trim()).filter((v) => v.length > 0),
        }))
        .filter((o) => o.title.length > 0 && o.values.length > 0),
    [options],
  )

  useEffect(() => {
    if (!currencies.includes(currency) && currencies.length > 0) {
      setCurrency(currencies[0])
    }
  }, [currencies, currency])

  useEffect(() => {
    if (activeImage && imageUrls.includes(activeImage)) return
    setActiveImage(
      thumbnailUrl && imageUrls.includes(thumbnailUrl) ? thumbnailUrl : (imageUrls[0] ?? ""),
    )
  }, [activeImage, imageUrls, thumbnailUrl])

  useEffect(() => {
    const firstVariant = selectedVariants[0]
    setSelectedOptions((prev) => {
      const next: Record<string, string> = {}
      let changed = Object.keys(prev).length !== validOptions.length
      for (const opt of validOptions) {
        const current = prev[opt.title]
        if (current && opt.values.includes(current)) {
          next[opt.title] = current
        } else {
          const val = firstVariant?.options[opt.title] ?? opt.values[0]
          if (val) {
            next[opt.title] = val
          }
          if (next[opt.title] !== current) {
            changed = true
          }
        }
      }
      if (!changed) {
        for (const k of Object.keys(next)) {
          if (next[k] !== prev[k]) {
            changed = true
            break
          }
        }
      }
      return changed ? next : prev
    })
  }, [validOptions, selectedVariants])

  const activeVariant = useMemo(() => {
    if (selectedVariants.length === 0) return null
    if (validOptions.length === 0) return selectedVariants[0]
    return (
      selectedVariants.find((v) =>
        validOptions.every(
          (opt) =>
            !selectedOptions[opt.title] || v.options[opt.title] === selectedOptions[opt.title],
        ),
      ) ?? selectedVariants[0]
    )
  }, [validOptions, selectedOptions, selectedVariants])

  const displayPrice = activeVariant ? getVariantPrice(activeVariant, currency) : ""
  const stockQty = activeVariant ? sellableStockBySku[activeVariant.skuCode] : undefined

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <div className="bg-muted/60 inline-flex rounded-lg border p-0.5">
          <button
            type="button"
            aria-label="桌面预览"
            onClick={() => setViewport("desktop")}
            className={cn(
              "inline-flex items-center gap-1 rounded-md px-2 py-1 text-xs font-medium",
              viewport === "desktop"
                ? "bg-background shadow-xs text-foreground"
                : "text-muted-foreground",
            )}
          >
            <MonitorIcon className="size-3.5" />
            桌面
          </button>
          <button
            type="button"
            aria-label="移动预览"
            onClick={() => setViewport("mobile")}
            className={cn(
              "inline-flex items-center gap-1 rounded-md px-2 py-1 text-xs font-medium",
              viewport === "mobile"
                ? "bg-background shadow-xs text-foreground"
                : "text-muted-foreground",
            )}
          >
            <SmartphoneIcon className="size-3.5" />
            移动
          </button>
        </div>

        <select
          aria-label="预览币种"
          value={currency}
          onChange={(e) => setCurrency(e.target.value)}
          className="bg-background h-7 rounded-md border px-2 font-mono text-xs"
        >
          {currencies.map((cur) => (
            <option key={cur} value={cur}>
              {cur}
            </option>
          ))}
        </select>
      </div>

      <div
        className={cn(
          "bg-background mx-auto overflow-hidden rounded-xl border p-4 transition-all",
          viewport === "mobile" ? "max-w-[300px]" : "w-full",
        )}
      >
        <div
          className={cn(
            "grid gap-4",
            viewport === "desktop" ? "sm:grid-cols-[150px_1fr]" : "grid-cols-1",
          )}
        >
          <div className="space-y-2">
            <div className="bg-muted/40 flex aspect-square items-center justify-center overflow-hidden rounded-lg border">
              {activeImage && !brokenImages[activeImage] ? (
                <img
                  src={activeImage}
                  alt={title || "商品主图"}
                  className="size-full object-cover"
                  onError={() => setBrokenImages((prev) => ({ ...prev, [activeImage]: true }))}
                />
              ) : (
                <div className="text-muted-foreground flex flex-col items-center gap-1 text-xs">
                  <ImageOffIcon className="size-5" />
                  <span>{activeImage ? "图片加载失败" : "暂无图片"}</span>
                </div>
              )}
            </div>
            {imageUrls.length > 1 && (
              <div className="flex flex-wrap gap-1.5">
                {imageUrls.slice(0, 5).map((url) => (
                  <button
                    key={url}
                    type="button"
                    onClick={() => setActiveImage(url)}
                    className={cn(
                      "size-9 overflow-hidden rounded border",
                      activeImage === url
                        ? "border-primary ring-primary/30 ring-2"
                        : "opacity-75 hover:opacity-100",
                    )}
                  >
                    {brokenImages[url] ? (
                      <div className="bg-muted flex size-full items-center justify-center">
                        <ImageOffIcon className="text-muted-foreground size-3" />
                      </div>
                    ) : (
                      <img
                        src={url}
                        alt=""
                        className="size-full object-cover"
                        onError={() => setBrokenImages((prev) => ({ ...prev, [url]: true }))}
                      />
                    )}
                  </button>
                ))}
              </div>
            )}
          </div>

          <div className="min-w-0 space-y-2.5">
            <div>
              <div className="truncate text-sm font-semibold">{title.trim() || "未命名商品"}</div>
              {subtitle.trim() && (
                <div className="text-muted-foreground text-xs">{subtitle.trim()}</div>
              )}
            </div>

            <div className="font-mono text-lg font-bold tracking-tight">
              {displayPrice ? `${currency} ${displayPrice}` : `${currency} —`}
            </div>

            {validOptions.map((opt) => (
              <div key={opt.title} className="space-y-1">
                <div className="text-muted-foreground text-xs">{opt.title}</div>
                <div className="flex flex-wrap gap-1.5">
                  {opt.values.map((val) => {
                    const active = selectedOptions[opt.title] === val
                    return (
                      <button
                        key={val}
                        type="button"
                        onClick={() =>
                          setSelectedOptions((prev) => ({ ...prev, [opt.title]: val }))
                        }
                        className={cn(
                          "rounded-md border px-2 py-0.5 text-xs font-medium transition-colors",
                          active
                            ? "border-primary bg-primary/10 text-primary"
                            : "bg-background text-muted-foreground hover:text-foreground",
                        )}
                      >
                        {val}
                      </button>
                    )
                  })}
                </div>
              </div>
            ))}

            {activeVariant && (
              <div className="text-muted-foreground space-y-0.5 border-t pt-2 text-xs">
                <div>
                  SKU：
                  <span className="font-mono text-foreground">{activeVariant.platformSku}</span>
                </div>
                <div>
                  库存：
                  <span
                    className={cn(
                      "font-mono",
                      stockQty === 0 ? "text-amber-700" : "text-foreground",
                    )}
                  >
                    {stockQty == null ? "—" : stockQty === 0 ? "缺货 (0)" : `${stockQty} 件`}
                  </span>
                </div>
              </div>
            )}

            <Button
              type="button"
              size="sm"
              className="w-full rounded-lg"
              disabled={!displayPrice || stockQty === 0}
            >
              {stockQty === 0 ? "暂时缺货" : "加入购物车"}
            </Button>

            {description.trim() && (
              <p className="text-muted-foreground line-clamp-3 border-t pt-2 text-xs leading-relaxed">
                {description.trim()}
              </p>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
