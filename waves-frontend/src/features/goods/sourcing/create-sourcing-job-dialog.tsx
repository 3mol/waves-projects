import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Label } from "@/components/ui/label"
import { parseOfferInputPreview } from "@/features/goods/sourcing/sourcing-utils"
import { useCreateSourcingJob } from "@/lib/queries/use-sourcing"
import type { SourcingProvidersResponse } from "@/lib/schemas/sourcing"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

interface CreateSourcingJobDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  providersInfo?: SourcingProvidersResponse
}

export function CreateSourcingJobDialog({
  open,
  onOpenChange,
  providersInfo,
}: CreateSourcingJobDialogProps) {
  const [rawInput, setRawInput] = useState("")
  const [provider, setProvider] = useState("MOCK_1688")
  const [mediaUploader, setMediaUploader] = useState("LOCAL_MOCK")
  const [translateEn, setTranslateEn] = useState(false)
  const [includeDetailImages, setIncludeDetailImages] = useState(false)

  const createJob = useCreateSourcingJob()

  useEffect(() => {
    if (!providersInfo) return
    const apify = providersInfo.providers.find((p) => p.providerCode === "APIFY_1688")
    const baseAsset = providersInfo.mediaUploaders.find((u) => u.providerCode === "BASE_ASSET")
    if (apify?.available) {
      setProvider("APIFY_1688")
      setMediaUploader(baseAsset?.available ? "BASE_ASSET" : "LOCAL_MOCK")
    } else {
      setProvider("MOCK_1688")
      setMediaUploader("LOCAL_MOCK")
    }
  }, [providersInfo])

  const preview = useMemo(() => parseOfferInputPreview(rawInput), [rawInput])
  const maxUrls = providersInfo?.maxUrlsPerJob ?? 20
  const selectedProviderInfo = providersInfo?.providers.find((p) => p.providerCode === provider)
  const selectedUploaderInfo = providersInfo?.mediaUploaders.find(
    (u) => u.providerCode === mediaUploader,
  )

  const overLimit = preview.offerIds.length > maxUrls
  const canSubmit =
    preview.offerIds.length > 0 &&
    !overLimit &&
    (selectedProviderInfo?.available ?? true) &&
    (selectedUploaderInfo?.available ?? true) &&
    !createJob.isPending

  async function handleSubmit() {
    if (!canSubmit) return
    try {
      const job = await createJob.mutateAsync({
        offerUrls: preview.offerIds,
        provider,
        mediaUploader,
        translateTo: translateEn ? "en" : null,
        includeDetailImages,
      })
      toast.success(
        job.status === "RUNNING"
          ? `已提交采集任务 ${job.jobCode}，正在后台轮询`
          : `采集完成：成功 ${job.succeededCount} 条，失败 ${job.failedCount} 条`,
      )
      setRawInput("")
      onOpenChange(false)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "提交采集任务失败")
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>新建 1688 货源采集</DialogTitle>
          <DialogDescription>
            支持粘贴 1688 商品链接或纯数字 offerId（每行或逗号分隔）。图片将自动归档至素材中心（
            RustFS/S3），集合标签为「平台-offerId-标题」；采集结果仅落入草稿箱，需人工确认后才创建正式
            SPU/SKU。
          </DialogDescription>
        </DialogHeader>

        <div className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="sourcing-offer-urls">1688 商品链接 / OfferID</Label>
            <textarea
              id="sourcing-offer-urls"
              rows={5}
              value={rawInput}
              onChange={(e) => setRawInput(e.target.value)}
              placeholder={"https://detail.1688.com/offer/1016049101328.html\n1057376718563"}
              className="border-input bg-background placeholder:text-muted-foreground focus-visible:ring-ring w-full rounded-md border px-3 py-2 font-mono text-xs focus-visible:ring-1 focus-visible:outline-none"
            />
            <div className="flex flex-wrap items-center gap-3 text-xs">
              <span
                className={overLimit ? "text-destructive font-medium" : "text-muted-foreground"}
              >
                已识别有效商品 <strong className="font-mono">{preview.offerIds.length}</strong> /{" "}
                {maxUrls} 条
              </span>
              {preview.duplicateCount > 0 ? (
                <span className="text-muted-foreground">
                  已自动去重 {preview.duplicateCount} 条
                </span>
              ) : null}
              {preview.invalidInputs.length > 0 ? (
                <span className="text-amber-600 dark:text-amber-400">
                  忽略无效输入 {preview.invalidInputs.length} 条
                </span>
              ) : null}
              {provider === "APIFY_1688" && preview.offerIds.length > 0 ? (
                <span className="text-b2-accent ml-auto font-mono">
                  预估费用 ≈ ${preview.estimatedCostUsd.toFixed(3)} USD
                </span>
              ) : null}
            </div>
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="sourcing-provider">采集通道</Label>
              <select
                id="sourcing-provider"
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
                value={provider}
                onChange={(e) => setProvider(e.target.value)}
              >
                {(
                  providersInfo?.providers ?? [
                    { providerCode: "APIFY_1688", available: false, unavailableReason: "加载中" },
                    { providerCode: "MOCK_1688", available: true, unavailableReason: null },
                  ]
                ).map((p) => (
                  <option key={p.providerCode} value={p.providerCode}>
                    {p.providerCode} {p.available ? "（就绪）" : "（未配置）"}
                  </option>
                ))}
              </select>
              {selectedProviderInfo && !selectedProviderInfo.available ? (
                <p className="text-destructive text-[11px]">
                  {selectedProviderInfo.unavailableReason}
                </p>
              ) : null}
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="sourcing-uploader">素材归档通道</Label>
              <select
                id="sourcing-uploader"
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
                value={mediaUploader}
                onChange={(e) => setMediaUploader(e.target.value)}
              >
                {(
                  providersInfo?.mediaUploaders ?? [
                    { providerCode: "BASE_ASSET", available: true, unavailableReason: null },
                    { providerCode: "LOCAL_MOCK", available: true, unavailableReason: null },
                  ]
                ).map((u) => (
                  <option key={u.providerCode} value={u.providerCode}>
                    {u.providerCode === "BASE_ASSET"
                      ? "素材中心（RustFS/S3）"
                      : "LOCAL_MOCK（内存调试）"}{" "}
                    {u.available ? "（就绪）" : "（不可用）"}
                  </option>
                ))}
              </select>
              {selectedUploaderInfo && !selectedUploaderInfo.available ? (
                <p className="text-destructive text-[11px]">
                  {selectedUploaderInfo.unavailableReason}
                </p>
              ) : null}
            </div>
          </div>

          <div className="bg-muted/40 space-y-2.5 rounded-lg border p-3">
            <label
              htmlFor="sourcing-translate-en"
              className="flex cursor-pointer items-center gap-2 text-sm"
            >
              <Checkbox
                id="sourcing-translate-en"
                checked={translateEn}
                onCheckedChange={(v) => setTranslateEn(v === true)}
              />
              <span>同步请求英文译文（`translateTo: en`，保留中文原字段）</span>
            </label>
            <label
              htmlFor="sourcing-detail-images"
              className="flex cursor-pointer items-center gap-2 text-sm"
            >
              <Checkbox
                id="sourcing-detail-images"
                checked={includeDetailImages}
                onCheckedChange={(v) => setIncludeDetailImages(v === true)}
              />
              <span>同时转存商品详情图至素材中心（默认关闭，避免长图过多拖慢采集）</span>
            </label>
          </div>
        </div>

        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            取消
          </Button>
          <Button onClick={handleSubmit} disabled={!canSubmit}>
            {createJob.isPending ? "提交中..." : "开始采集"}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
