import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { splitImageUrlList } from "@/lib/schemas/asset"
import { cn } from "@/lib/utils"
import { ChevronLeftIcon, ChevronRightIcon, ExternalLinkIcon, ImageOffIcon } from "lucide-react"
import { useState } from "react"

export function resolveDisplayAssetUrl(url: string, origin?: string): string {
  const trimmed = url.trim()
  if (!trimmed) return ""
  if (/^https?:\/\//i.test(trimmed)) return trimmed
  if (trimmed.startsWith("/") && !trimmed.startsWith("//") && !/\s/.test(trimmed)) {
    const base =
      origin?.trim().replace(/\/+$/, "") ||
      (typeof window !== "undefined" ? window.location.origin.replace(/\/+$/, "") : "")
    return base ? `${base}${trimmed}` : trimmed
  }
  return trimmed
}

export function GoodsThumbnail({
  images,
  alt = "",
  className,
}: {
  images: string
  alt?: string
  className?: string
}) {
  const urls = splitImageUrlList(images)
  const firstUrl = urls[0]
  const [failedUrl, setFailedUrl] = useState<string | null>(null)

  if (!firstUrl || failedUrl === firstUrl) {
    return (
      <div
        className={cn(
          "bg-muted/50 text-muted-foreground flex size-9 shrink-0 items-center justify-center rounded-md border",
          className,
        )}
      >
        <ImageOffIcon className="size-4" />
      </div>
    )
  }

  return (
    <div
      className={cn(
        "bg-muted/40 relative size-9 shrink-0 overflow-hidden rounded-md border",
        className,
      )}
    >
      <img
        src={resolveDisplayAssetUrl(firstUrl)}
        alt={alt}
        className="size-full object-cover"
        onError={() => setFailedUrl(firstUrl)}
      />
      {urls.length > 1 && (
        <span className="bg-background/90 text-foreground absolute right-0 bottom-0 rounded-tl px-1 text-[9px] leading-tight font-medium">
          {urls.length}
        </span>
      )}
    </div>
  )
}

export function GoodsImageLightbox({
  urls,
  index,
  onIndexChange,
  onClose,
}: {
  urls: string[]
  index: number | null
  onIndexChange: (nextIndex: number) => void
  onClose: () => void
}) {
  const open = index !== null && index >= 0 && index < urls.length
  const activeUrl = open ? resolveDisplayAssetUrl(urls[index]) : ""

  return (
    <Dialog open={open} onOpenChange={(next) => !next && onClose()}>
      <DialogContent className="max-w-3xl">
        <DialogHeader>
          <DialogTitle>
            图片预览（{(index ?? 0) + 1} / {urls.length}）
          </DialogTitle>
          <DialogDescription className="truncate font-mono text-xs">{activeUrl}</DialogDescription>
        </DialogHeader>
        {open && (
          <div className="space-y-3">
            <div className="bg-muted/30 relative flex max-h-[65vh] min-h-[240px] items-center justify-center overflow-hidden rounded-lg border p-2">
              <img
                src={activeUrl}
                alt={`图片 ${(index ?? 0) + 1}`}
                className="max-h-[60vh] w-auto rounded object-contain"
              />
            </div>
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={urls.length <= 1 || index === 0}
                  onClick={() => onIndexChange(Math.max(0, (index ?? 0) - 1))}
                >
                  <ChevronLeftIcon className="size-4" />
                  上一张
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={urls.length <= 1 || index === urls.length - 1}
                  onClick={() => onIndexChange(Math.min(urls.length - 1, (index ?? 0) + 1))}
                >
                  下一张
                  <ChevronRightIcon className="size-4" />
                </Button>
              </div>
              <Button type="button" variant="outline" size="sm" asChild>
                <a href={activeUrl} target="_blank" rel="noreferrer">
                  <ExternalLinkIcon className="size-3.5" />
                  新窗口打开
                </a>
              </Button>
            </div>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}

export function GoodsImageGallery({
  images,
  emptyText = "暂无图片",
}: {
  images: string
  emptyText?: string
}) {
  const urls = Array.from(new Set(splitImageUrlList(images)))
  const [brokenMap, setBrokenMap] = useState<Record<string, boolean>>({})
  const [previewIdx, setPreviewIdx] = useState<number | null>(null)

  if (urls.length === 0) {
    return (
      <div className="text-muted-foreground rounded-xl border border-dashed px-4 py-6 text-center text-sm">
        {emptyText}
      </div>
    )
  }

  return (
    <>
      <div className="flex flex-wrap gap-3 rounded-xl border p-4">
        {urls.map((rawUrl, idx) => {
          const url = resolveDisplayAssetUrl(rawUrl)
          const broken = Boolean(brokenMap[rawUrl])
          return (
            <button
              key={rawUrl}
              type="button"
              onClick={() => setPreviewIdx(idx)}
              className={cn(
                "bg-muted/30 group relative size-24 overflow-hidden rounded-lg border text-left transition hover:border-primary",
                idx === 0 && "border-primary/60 ring-primary/20 ring-2",
              )}
              title={url}
            >
              {broken ? (
                <div className="text-muted-foreground flex size-full flex-col items-center justify-center gap-1 text-[10px]">
                  <ImageOffIcon className="size-5" />
                  <span>加载失败</span>
                </div>
              ) : (
                <img
                  src={url}
                  alt={`图片 ${idx + 1}`}
                  className="size-full object-cover transition group-hover:scale-105"
                  onError={() => setBrokenMap((prev) => ({ ...prev, [rawUrl]: true }))}
                />
              )}
              {idx === 0 && (
                <span className="bg-primary text-primary-foreground absolute top-1 left-1 rounded px-1.5 py-0.5 text-[10px] font-medium">
                  主图
                </span>
              )}
            </button>
          )
        })}
      </div>
      <GoodsImageLightbox
        urls={urls}
        index={previewIdx}
        onIndexChange={setPreviewIdx}
        onClose={() => setPreviewIdx(null)}
      />
    </>
  )
}
