import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { uploadAsset } from "@/lib/api/assets"
import { ApiError } from "@/lib/api/client"
import { useAssets, useStorageRuntimeInfo } from "@/lib/queries/use-assets"
import {
  type AssetBizScope,
  type AssetType,
  type MediaAsset,
  formatFileSize,
  resolveAbsoluteAssetUrl,
  validateAssetFile,
} from "@/lib/schemas/asset"
import { cn } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { CheckIcon, FileIcon, FilmIcon, SearchIcon, UploadIcon } from "lucide-react"
import { useMemo, useRef, useState } from "react"
import { toast } from "sonner"

export interface AssetUploadPickerProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  onSelect: (urls: string[]) => void
  assetType?: AssetType
  bizScope?: AssetBizScope
  multiple?: boolean
  title?: string
}

export function AssetUploadPicker({
  open,
  onOpenChange,
  onSelect,
  assetType = "IMAGE",
  bizScope = "GOODS",
  multiple = true,
  title = "上传或选择素材",
}: AssetUploadPickerProps) {
  const queryClient = useQueryClient()
  const fileInputRef = useRef<HTMLInputElement | null>(null)
  const [tab, setTab] = useState<"upload" | "library">("library")
  const [keyword, setKeyword] = useState("")
  const [page, setPage] = useState(0)
  const [selectedMap, setSelectedMap] = useState<Map<string, MediaAsset>>(() => new Map())
  const [uploading, setUploading] = useState(false)
  const [uploadProgress, setUploadProgress] = useState<number>(0)
  const [uploadStatus, setUploadStatus] = useState<string | null>(null)

  const runtimeInfoQuery = useStorageRuntimeInfo()
  const assetsQuery = useAssets({
    page,
    size: 12,
    assetType,
    visibility: "PUBLIC",
    keyword: keyword.trim() || undefined,
  })

  const accept = useMemo(() => {
    if (assetType === "IMAGE") return ".jpg,.jpeg,.png,.webp,.gif,image/*"
    if (assetType === "VIDEO") return ".mp4,.webm,.mov,video/*"
    return undefined
  }, [assetType])

  function resetAndClose(nextOpen: boolean) {
    if (!nextOpen) {
      setSelectedMap(new Map())
      setUploadProgress(0)
      setUploadStatus(null)
    }
    onOpenChange(nextOpen)
  }

  function toggleSelect(asset: MediaAsset) {
    setSelectedMap((prev) => {
      const next = new Map(prev)
      if (next.has(asset.assetCode)) {
        next.delete(asset.assetCode)
      } else {
        if (!multiple) next.clear()
        next.set(asset.assetCode, asset)
      }
      return next
    })
  }

  async function handleFilesChosen(fileList: FileList | null) {
    if (!fileList || fileList.length === 0) return
    const files = Array.from(fileList)
    setUploading(true)
    setUploadProgress(0)
    const uploaded: MediaAsset[] = []
    try {
      for (let i = 0; i < files.length; i++) {
        const file = files[i]
        if (!file) continue
        const validationError = validateAssetFile(file, runtimeInfoQuery.data)
        if (validationError) {
          toast.error(validationError)
          continue
        }
        setUploadStatus(`正在上传 (${i + 1}/${files.length}): ${file.name}`)
        const saved = await uploadAsset(file, { bizScope, visibility: "PUBLIC" }, (pct) =>
          setUploadProgress(pct),
        )
        uploaded.push(saved)
      }
      if (uploaded.length > 0) {
        await queryClient.invalidateQueries({ queryKey: ["base-assets"] })
        setSelectedMap((prev) => {
          const next = new Map(prev)
          if (!multiple) next.clear()
          for (const item of uploaded) {
            next.set(item.assetCode, item)
          }
          return next
        })
        toast.success(`成功上传 ${uploaded.length} 个素材`)
        setTab("library")
        setPage(0)
      }
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setUploading(false)
      setUploadStatus(null)
      if (fileInputRef.current) fileInputRef.current.value = ""
    }
  }

  function handleConfirm() {
    const urls = Array.from(selectedMap.values()).map((asset) => resolveAbsoluteAssetUrl(asset))
    if (urls.length === 0) return
    onSelect(urls)
    resetAndClose(false)
  }

  const assets = assetsQuery.data?.content ?? []
  const totalPages = Math.max(
    1,
    Math.ceil((assetsQuery.data?.total ?? 0) / (assetsQuery.data?.size ?? 12)),
  )

  return (
    <Dialog open={open} onOpenChange={resetAndClose}>
      <DialogContent className="max-h-[90vh] max-w-3xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>
            可直接上传新素材或从公开素材库挑选（自动适配当前访问入口域名）。
          </DialogDescription>
        </DialogHeader>

        <div className="space-y-4">
          <div className="bg-muted/50 grid w-full grid-cols-2 gap-1 rounded-lg p-1">
            <button
              type="button"
              onClick={() => setTab("library")}
              className={cn(
                "rounded-md py-1.5 text-xs font-medium transition",
                tab === "library"
                  ? "bg-background text-foreground shadow-xs"
                  : "text-muted-foreground hover:text-foreground",
              )}
            >
              素材库选择
            </button>
            <button
              type="button"
              onClick={() => setTab("upload")}
              className={cn(
                "rounded-md py-1.5 text-xs font-medium transition",
                tab === "upload"
                  ? "bg-background text-foreground shadow-xs"
                  : "text-muted-foreground hover:text-foreground",
              )}
            >
              本地上传
            </button>
          </div>

          {tab === "library" && (
            <div className="space-y-3">
              <div className="flex gap-2">
                <div className="relative flex-1">
                  <SearchIcon className="text-muted-foreground absolute top-2.5 left-2.5 size-4" />
                  <Input
                    value={keyword}
                    onChange={(e) => {
                      setKeyword(e.target.value)
                      setPage(0)
                    }}
                    placeholder="搜索文件名、编码或标签…"
                    className="h-9 pl-8 text-xs"
                  />
                </div>
              </div>

              {assetsQuery.isLoading ? (
                <div className="text-muted-foreground py-12 text-center text-sm">加载中…</div>
              ) : assets.length === 0 ? (
                <div className="text-muted-foreground rounded-lg border border-dashed py-12 text-center text-sm">
                  暂无可选公开素材，切换到「本地上传」添加
                </div>
              ) : (
                <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-3 md:grid-cols-4">
                  {assets.map((asset) => {
                    const selected = selectedMap.has(asset.assetCode)
                    return (
                      <button
                        key={asset.assetCode}
                        type="button"
                        onClick={() => toggleSelect(asset)}
                        className={cn(
                          "group relative overflow-hidden rounded-lg border text-left transition",
                          selected
                            ? "border-primary ring-primary/30 ring-2"
                            : "hover:border-primary/50",
                        )}
                      >
                        <div className="bg-muted/40 flex aspect-square items-center justify-center overflow-hidden">
                          {asset.assetType === "IMAGE" ? (
                            <img
                              src={asset.accessPath}
                              alt={asset.originalName}
                              className="size-full object-cover"
                            />
                          ) : asset.assetType === "VIDEO" ? (
                            <FilmIcon className="text-muted-foreground size-8" />
                          ) : (
                            <FileIcon className="text-muted-foreground size-8" />
                          )}
                        </div>
                        {selected && (
                          <span className="bg-primary text-primary-foreground absolute top-1.5 right-1.5 flex size-5 items-center justify-center rounded-full shadow">
                            <CheckIcon className="size-3" />
                          </span>
                        )}
                        <div className="bg-background space-y-0.5 border-t px-2 py-1.5">
                          <div
                            className="truncate text-[11px] font-medium"
                            title={asset.originalName}
                          >
                            {asset.originalName}
                          </div>
                          <div className="text-muted-foreground text-[10px]">
                            {formatFileSize(asset.sizeBytes)}
                          </div>
                        </div>
                      </button>
                    )
                  })}
                </div>
              )}

              {totalPages > 1 && (
                <div className="flex items-center justify-end gap-2 pt-1 text-xs">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={page === 0}
                    onClick={() => setPage((p) => Math.max(0, p - 1))}
                  >
                    上一页
                  </Button>
                  <span className="text-muted-foreground">
                    {page + 1} / {totalPages}
                  </span>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={page + 1 >= totalPages}
                    onClick={() => setPage((p) => p + 1)}
                  >
                    下一页
                  </Button>
                </div>
              )}
            </div>
          )}

          {tab === "upload" && (
            <div>
              <div
                onDragOver={(e) => e.preventDefault()}
                onDrop={(e) => {
                  e.preventDefault()
                  void handleFilesChosen(e.dataTransfer.files)
                }}
                className="flex flex-col items-center justify-center gap-3 rounded-lg border-2 border-dashed p-10 text-center"
              >
                <UploadIcon className="text-muted-foreground size-8" />
                <div className="space-y-1">
                  <div className="text-sm font-medium">拖拽文件到此处，或点击选择</div>
                  <div className="text-muted-foreground text-xs">
                    {assetType === "IMAGE"
                      ? "支持 jpg / jpeg / png / webp / gif（最大 20MB）"
                      : assetType === "VIDEO"
                        ? "支持 mp4 / webm / mov（最大 256MB）"
                        : "支持常用图片、视频与文档格式"}
                  </div>
                </div>
                <input
                  ref={fileInputRef}
                  type="file"
                  accept={accept}
                  multiple={multiple}
                  className="hidden"
                  onChange={(e) => void handleFilesChosen(e.target.files)}
                />
                <Button
                  type="button"
                  size="sm"
                  disabled={uploading}
                  onClick={() => fileInputRef.current?.click()}
                >
                  {uploading ? "上传中…" : "选择文件"}
                </Button>
                {uploading && (
                  <div className="w-full max-w-xs space-y-1 pt-2">
                    <div className="bg-muted h-2 overflow-hidden rounded-full">
                      <div
                        className="bg-primary h-full transition-all"
                        style={{ width: `${uploadProgress}%` }}
                      />
                    </div>
                    <div className="text-muted-foreground text-[11px]">
                      {uploadStatus} ({uploadProgress}%)
                    </div>
                  </div>
                )}
              </div>
            </div>
          )}
        </div>

        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => resetAndClose(false)}>
            取消
          </Button>
          <Button type="button" disabled={selectedMap.size === 0} onClick={handleConfirm}>
            确认选择{selectedMap.size > 0 ? `（${selectedMap.size}）` : ""}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
