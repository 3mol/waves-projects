import { PermissionGate } from "@/components/auth/permission-gate"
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
import { Label } from "@/components/ui/label"
import { AuditTimeCell, B2Badge, B2PageHeader } from "@/features/common/b2"
import { uploadAsset } from "@/lib/api/assets"
import { ApiError } from "@/lib/api/client"
import { useAssets, useDeleteAsset, useStorageRuntimeInfo } from "@/lib/queries/use-assets"
import {
  type AssetBizScope,
  AssetBizScopeLabels,
  type AssetType,
  AssetTypeLabels,
  type AssetVisibility,
  AssetVisibilityLabels,
  type MediaAsset,
  formatFileSize,
  resolveAbsoluteAssetUrl,
  validateAssetFile,
} from "@/lib/schemas/asset"
import { cn, formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import {
  CopyIcon,
  DownloadIcon,
  FileIcon,
  FilmIcon,
  SearchIcon,
  Trash2Icon,
  UploadIcon,
} from "lucide-react"
import { useRef, useState } from "react"
import { toast } from "sonner"

type AssetsSearch = {
  page?: number
  size?: number
  assetType?: AssetType
  bizScope?: AssetBizScope
  visibility?: AssetVisibility
  keyword?: string
}

export const Route = createFileRoute("/_authed/base/assets/")({
  validateSearch: (search: Record<string, unknown>): AssetsSearch => ({
    page: typeof search.page === "number" ? search.page : Number(search.page) || 0,
    size: typeof search.size === "number" ? search.size : Number(search.size) || 20,
    assetType:
      search.assetType === "IMAGE" || search.assetType === "VIDEO" || search.assetType === "FILE"
        ? search.assetType
        : undefined,
    bizScope:
      search.bizScope === "GOODS" || search.bizScope === "GENERAL" || search.bizScope === "TASK"
        ? search.bizScope
        : undefined,
    visibility:
      search.visibility === "PUBLIC" || search.visibility === "PRIVATE"
        ? search.visibility
        : undefined,
    keyword: typeof search.keyword === "string" ? search.keyword : undefined,
  }),
  component: MediaAssetsPage,
})

const TYPE_TABS: Array<{ value: AssetType | undefined; label: string }> = [
  { value: undefined, label: "全部" },
  { value: "IMAGE", label: "图片" },
  { value: "VIDEO", label: "视频" },
  { value: "FILE", label: "文件" },
]

function MediaAssetsPage() {
  const search = Route.useSearch()
  const navigate = Route.useNavigate()
  const queryClient = useQueryClient()
  const fileInputRef = useRef<HTMLInputElement | null>(null)

  const [keywordInput, setKeywordInput] = useState(search.keyword ?? "")
  const [uploadOpen, setUploadOpen] = useState(false)
  const [uploadScope, setUploadScope] = useState<AssetBizScope>("GOODS")
  const [uploadVisibility, setUploadVisibility] = useState<AssetVisibility>("PUBLIC")
  const [uploadTags, setUploadTags] = useState("")
  const [uploading, setUploading] = useState(false)
  const [uploadProgress, setUploadProgress] = useState(0)
  const [uploadStatus, setUploadStatus] = useState<string | null>(null)
  const [previewAsset, setPreviewAsset] = useState<MediaAsset | null>(null)
  const [deleteTarget, setDeleteTarget] = useState<MediaAsset | null>(null)

  const runtimeInfoQuery = useStorageRuntimeInfo()
  const assetsQuery = useAssets({
    page: search.page ?? 0,
    size: search.size ?? 20,
    assetType: search.assetType,
    bizScope: search.bizScope,
    visibility: search.visibility,
    keyword: search.keyword,
  })
  const deleteMutation = useDeleteAsset()

  function updateSearch(patch: Partial<AssetsSearch>) {
    void navigate({
      search: (prev) => ({
        ...prev,
        ...patch,
      }),
    })
  }

  async function handleUploadFiles(fileList: FileList | null) {
    if (!fileList || fileList.length === 0) return
    const files = Array.from(fileList)
    setUploading(true)
    setUploadProgress(0)
    let successCount = 0
    try {
      for (let i = 0; i < files.length; i++) {
        const file = files[i]
        if (!file) continue
        const err = validateAssetFile(file, runtimeInfoQuery.data)
        if (err) {
          toast.error(err)
          continue
        }
        setUploadStatus(`正在上传 (${i + 1}/${files.length}): ${file.name}`)
        await uploadAsset(
          file,
          {
            bizScope: uploadScope,
            visibility: uploadVisibility,
            tags: uploadTags,
          },
          (pct) => setUploadProgress(pct),
        )
        successCount++
      }
      if (successCount > 0) {
        toast.success(`成功上传 ${successCount} 个素材`)
        await queryClient.invalidateQueries({ queryKey: ["base-assets"] })
        setUploadOpen(false)
        setUploadTags("")
      }
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setUploading(false)
      setUploadProgress(0)
      setUploadStatus(null)
      if (fileInputRef.current) fileInputRef.current.value = ""
    }
  }

  async function handleCopy(text: string, label: string) {
    try {
      await navigator.clipboard.writeText(text)
      toast.success(`已复制${label}`)
    } catch {
      toast.error("复制失败，请手动选中复制")
    }
  }

  async function handleConfirmDelete() {
    if (!deleteTarget) return
    try {
      await deleteMutation.mutateAsync(deleteTarget.assetCode)
      toast.success("素材已删除")
      setDeleteTarget(null)
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  const assets = assetsQuery.data?.content ?? []
  const total = assetsQuery.data?.total ?? 0
  const page = assetsQuery.data?.page ?? search.page ?? 0
  const size = assetsQuery.data?.size ?? search.size ?? 20
  const totalPages = Math.max(1, Math.ceil(total / size))

  return (
    <div className="space-y-5">
      <div className="space-y-1">
        <B2PageHeader
          title="素材中心"
          actions={
            <PermissionGate permission="base:asset:write">
              <Button size="sm" className="rounded-lg" onClick={() => setUploadOpen(true)}>
                <UploadIcon className="mr-1.5 size-4" />
                上传素材
              </Button>
            </PermissionGate>
          }
        />
        <p className="text-muted-foreground text-xs">
          {runtimeInfoQuery.data
            ? `当前存储：${runtimeInfoQuery.data.provider.toUpperCase()} · 图片最大 ${formatFileSize(runtimeInfoQuery.data.maxImageSizeBytes)} / 视频最大 ${formatFileSize(runtimeInfoQuery.data.maxVideoSizeBytes)} / 文件最大 ${formatFileSize(runtimeInfoQuery.data.maxFileSizeBytes)}`
            : "统一管理图片、视频与文件素材（支持本地存储与 S3 / RustFS 无缝切换）"}
        </p>
      </div>

      {/* 分类 Tabs 与筛选栏 */}
      <div className="bg-card flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3">
        <div className="flex flex-wrap items-center gap-1.5">
          {TYPE_TABS.map((tab) => {
            const active = search.assetType === tab.value
            return (
              <button
                key={tab.label}
                type="button"
                onClick={() => updateSearch({ assetType: tab.value, page: 0 })}
                className={cn(
                  "rounded-md px-3 py-1.5 text-xs font-medium transition",
                  active
                    ? "bg-primary text-primary-foreground"
                    : "text-muted-foreground hover:bg-muted",
                )}
              >
                {tab.label}
              </button>
            )
          })}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label="业务域筛选"
            value={search.bizScope ?? ""}
            onChange={(e) =>
              updateSearch({
                bizScope: (e.target.value || undefined) as AssetBizScope | undefined,
                page: 0,
              })
            }
            className="bg-background h-8 rounded-md border px-2 text-xs"
          >
            <option value="">全部业务域</option>
            <option value="GOODS">商品</option>
            <option value="GENERAL">通用</option>
            <option value="TASK">任务</option>
          </select>

          <select
            aria-label="可见性筛选"
            value={search.visibility ?? ""}
            onChange={(e) =>
              updateSearch({
                visibility: (e.target.value || undefined) as AssetVisibility | undefined,
                page: 0,
              })
            }
            className="bg-background h-8 rounded-md border px-2 text-xs"
          >
            <option value="">全部可见性</option>
            <option value="PUBLIC">公开</option>
            <option value="PRIVATE">私有</option>
          </select>

          <form
            className="flex items-center gap-1.5"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({ keyword: keywordInput.trim() || undefined, page: 0 })
            }}
          >
            <div className="relative">
              <SearchIcon className="text-muted-foreground absolute top-2 left-2 size-4" />
              <Input
                value={keywordInput}
                onChange={(e) => setKeywordInput(e.target.value)}
                placeholder="文件名 / 编码 / 标签"
                className="h-8 w-48 pl-7 text-xs"
              />
            </div>
            <Button type="submit" variant="outline" size="sm" className="h-8 text-xs">
              筛选
            </Button>
          </form>
        </div>
      </div>

      {/* 资产网格 */}
      {assetsQuery.isLoading ? (
        <div className="text-muted-foreground py-16 text-center text-sm">加载中…</div>
      ) : assetsQuery.error ? (
        <div className="text-destructive rounded-lg border py-12 text-center text-sm">
          加载失败：{(assetsQuery.error as Error).message}
        </div>
      ) : assets.length === 0 ? (
        <div className="text-muted-foreground rounded-lg border border-dashed py-16 text-center text-sm">
          暂无匹配素材
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 md:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
          {assets.map((asset) => {
            const absUrl = resolveAbsoluteAssetUrl(asset)
            return (
              <div
                key={asset.assetCode}
                className="bg-card flex flex-col overflow-hidden rounded-xl border"
              >
                <button
                  type="button"
                  onClick={() => setPreviewAsset(asset)}
                  className="bg-muted/40 relative flex aspect-square items-center justify-center overflow-hidden"
                >
                  {asset.assetType === "IMAGE" && asset.visibility === "PUBLIC" ? (
                    <img
                      src={asset.accessPath}
                      alt={asset.originalName}
                      className="size-full object-cover transition hover:scale-105"
                    />
                  ) : asset.assetType === "VIDEO" ? (
                    <div className="flex flex-col items-center gap-1.5 text-muted-foreground">
                      <FilmIcon className="size-9" />
                      <span className="text-xs">点击播放视频</span>
                    </div>
                  ) : (
                    <div className="flex flex-col items-center gap-1.5 text-muted-foreground">
                      <FileIcon className="size-9" />
                      <span className="text-xs">{AssetTypeLabels[asset.assetType]}</span>
                    </div>
                  )}
                  <div className="absolute top-2 left-2 flex gap-1">
                    <B2Badge status={asset.visibility} labels={AssetVisibilityLabels} />
                  </div>
                </button>

                <div className="flex flex-1 flex-col justify-between gap-2 p-3">
                  <div className="space-y-1">
                    <div className="truncate text-xs font-semibold" title={asset.originalName}>
                      {asset.originalName}
                    </div>
                    <div className="text-muted-foreground flex items-center justify-between text-[11px]">
                      <span className="font-mono">{AssetBizScopeLabels[asset.bizScope]}</span>
                      <span>{formatFileSize(asset.sizeBytes)}</span>
                    </div>
                    {asset.tags && (
                      <div
                        className="text-muted-foreground truncate text-[10px]"
                        title={asset.tags}
                      >
                        #{asset.tags}
                      </div>
                    )}
                  </div>

                  <div className="border-t pt-1.5">
                    <AuditTimeCell createdAt={asset.createdAt} updatedAt={asset.updatedAt} />
                  </div>

                  <div className="flex items-center justify-between border-t pt-2">
                    <div className="flex items-center gap-1">
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        className="h-7 px-2 text-[11px]"
                        title="复制完整地址"
                        onClick={() => void handleCopy(absUrl, "完整地址")}
                      >
                        <CopyIcon className="mr-1 size-3" />
                        链接
                      </Button>
                      <a
                        href={`/api/base/assets/${encodeURIComponent(asset.assetCode)}/download`}
                        className="hover:bg-muted inline-flex h-7 items-center rounded-md px-2 text-[11px]"
                        title="下载文件"
                      >
                        <DownloadIcon className="size-3" />
                      </a>
                    </div>
                    <PermissionGate permission="base:asset:write">
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        className="text-muted-foreground hover:text-destructive h-7 px-1.5"
                        title="删除素材"
                        onClick={() => setDeleteTarget(asset)}
                      >
                        <Trash2Icon className="size-3.5" />
                      </Button>
                    </PermissionGate>
                  </div>
                </div>
              </div>
            )
          })}
        </div>
      )}

      {/* 分页 */}
      {total > 0 && (
        <div className="flex items-center justify-between text-xs text-muted-foreground">
          <span>共 {total} 条素材</span>
          <div className="flex items-center gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={page === 0}
              onClick={() => updateSearch({ page: Math.max(0, page - 1) })}
            >
              上一页
            </Button>
            <span>
              第 {page + 1} / {totalPages} 页
            </span>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={page + 1 >= totalPages}
              onClick={() => updateSearch({ page: page + 1 })}
            >
              下一页
            </Button>
          </div>
        </div>
      )}

      {/* 上传弹窗 */}
      <Dialog open={uploadOpen} onOpenChange={setUploadOpen}>
        <DialogContent className="max-w-lg">
          <DialogHeader>
            <DialogTitle>上传素材</DialogTitle>
            <DialogDescription>
              支持拖拽多文件上传；公开素材可用于商品主图与外部刊登，私有文件仅限授权下载。
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-4">
            <div className="grid grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <Label htmlFor="upload-scope" className="text-xs">
                  业务域
                </Label>
                <select
                  id="upload-scope"
                  value={uploadScope}
                  onChange={(e) => setUploadScope(e.target.value as AssetBizScope)}
                  className="bg-background h-9 w-full rounded-md border px-2 text-xs"
                >
                  <option value="GOODS">商品</option>
                  <option value="GENERAL">通用</option>
                  <option value="TASK">任务</option>
                </select>
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="upload-visibility" className="text-xs">
                  可见性
                </Label>
                <select
                  id="upload-visibility"
                  value={uploadVisibility}
                  onChange={(e) => setUploadVisibility(e.target.value as AssetVisibility)}
                  className="bg-background h-9 w-full rounded-md border px-2 text-xs"
                >
                  <option value="PUBLIC">公开（可外链/预览）</option>
                  <option value="PRIVATE">私有（需鉴权下载）</option>
                </select>
              </div>
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="upload-tags" className="text-xs">
                标签（可选，逗号分隔）
              </Label>
              <Input
                id="upload-tags"
                value={uploadTags}
                onChange={(e) => setUploadTags(e.target.value)}
                placeholder="例如：主图,夏季,2026"
                className="h-9 text-xs"
              />
            </div>

            <div
              onDragOver={(e) => e.preventDefault()}
              onDrop={(e) => {
                e.preventDefault()
                void handleUploadFiles(e.dataTransfer.files)
              }}
              className="flex flex-col items-center justify-center gap-2.5 rounded-lg border-2 border-dashed p-8 text-center"
            >
              <UploadIcon className="text-muted-foreground size-7" />
              <div className="text-xs text-muted-foreground">
                图片 ≤ 20MB · 文件 ≤ 100MB · 视频 ≤ 256MB
              </div>
              <input
                ref={fileInputRef}
                type="file"
                multiple
                className="hidden"
                onChange={(e) => void handleUploadFiles(e.target.files)}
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
                <div className="w-full space-y-1 pt-2">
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
        </DialogContent>
      </Dialog>

      {/* 预览弹窗 */}
      <Dialog open={previewAsset !== null} onOpenChange={(o) => !o && setPreviewAsset(null)}>
        <DialogContent className="max-w-3xl">
          {previewAsset && (
            <>
              <DialogHeader>
                <DialogTitle className="truncate">{previewAsset.originalName}</DialogTitle>
                <DialogDescription className="font-mono text-xs">
                  {previewAsset.assetCode} · {previewAsset.contentType} ·{" "}
                  {formatFileSize(previewAsset.sizeBytes)}
                </DialogDescription>
              </DialogHeader>
              <div className="bg-muted/30 flex max-h-[60vh] items-center justify-center overflow-auto rounded-lg border p-3">
                {previewAsset.assetType === "IMAGE" ? (
                  <img
                    src={previewAsset.accessPath}
                    alt={previewAsset.originalName}
                    className="max-h-[55vh] rounded object-contain"
                  />
                ) : previewAsset.assetType === "VIDEO" ? (
                  <video
                    src={previewAsset.accessPath}
                    controls
                    className="max-h-[55vh] w-full rounded"
                  >
                    <track kind="captions" />
                  </video>
                ) : (
                  <div className="space-y-3 py-8 text-center text-sm">
                    <FileIcon className="text-muted-foreground mx-auto size-12" />
                    <div className="text-muted-foreground">通用文件不支持内嵌预览</div>
                    <a
                      href={`/api/base/assets/${encodeURIComponent(previewAsset.assetCode)}/download`}
                      className="bg-primary text-primary-foreground inline-flex h-9 items-center rounded-md px-4 text-xs font-medium"
                    >
                      <DownloadIcon className="mr-1.5 size-3.5" />
                      下载文件
                    </a>
                  </div>
                )}
              </div>
              <div className="text-muted-foreground flex flex-wrap items-center gap-x-4 gap-y-1 font-mono text-[11px]">
                <span>创建时间：{formatDateTime(previewAsset.createdAt)}</span>
                <span>修改时间：{formatDateTime(previewAsset.updatedAt)}</span>
              </div>
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="text-muted-foreground truncate font-mono">
                  {previewAsset.accessPath}
                </span>
                <div className="flex gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    onClick={() => void handleCopy(previewAsset.accessPath, "相对路径")}
                  >
                    复制相对路径
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    onClick={() =>
                      void handleCopy(resolveAbsoluteAssetUrl(previewAsset), "完整链接")
                    }
                  >
                    复制完整链接
                  </Button>
                </div>
              </div>
            </>
          )}
        </DialogContent>
      </Dialog>

      {/* 删除确认 */}
      <Dialog open={deleteTarget !== null} onOpenChange={(o) => !o && setDeleteTarget(null)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>确认删除素材</DialogTitle>
            <DialogDescription>
              删除后「{deleteTarget?.originalName}」对应的访问链接将失效。
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => setDeleteTarget(null)}>
              取消
            </Button>
            <Button
              type="button"
              variant="destructive"
              disabled={deleteMutation.isPending}
              onClick={() => void handleConfirmDelete()}
            >
              {deleteMutation.isPending ? "删除中…" : "确认删除"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
