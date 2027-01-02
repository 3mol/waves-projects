import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import { Input } from "@/components/ui/input"
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover"
import { AssetUploadPicker } from "@/features/base/asset-upload-picker"
import { B2Badge, B2DetailSkeleton, B2ErrorCard, ConfirmActionButton } from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import { listSellableInventory } from "@/lib/api/inventory"
import { useActiveShops, useResolvedExchangeRates } from "@/lib/queries/use-base"
import { useSkuDetailsBySpu, useSkusBySpu, useSpu } from "@/lib/queries/use-goods"
import {
  usePrecheckSpuListing,
  usePublishSpuListing,
  useSaveSpuListingDraft,
  useSpuListingPrepare,
  useSpuPublishLogs,
  useSyncSpuListingSkus,
  useUnpublishSpuListing,
} from "@/lib/queries/use-spu-publish"
import { usePublishMetadata, useRetryProductPublish } from "@/lib/queries/use-sync"
import {
  type PublishOptionDto,
  type PublishValidationIssue,
  type PublishVariantDto,
  type SaveSpuListingRequest,
  type SpuChannelListingResponse,
  SpuPublishStatusLabels,
} from "@/lib/schemas/spu-publish"
import type { SalesPlatform } from "@/lib/schemas/sync"
import { cn } from "@/lib/utils"
import { useQuery, useQueryClient } from "@tanstack/react-query"
import { Link } from "@tanstack/react-router"
import {
  AlertCircleIcon,
  AlertTriangleIcon,
  ArrowLeftIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ChevronUpIcon,
  ImageOffIcon,
  ImagePlusIcon,
  Loader2Icon,
  PlusIcon,
  RefreshCwIcon,
  SaveIcon,
  SendIcon,
  StarIcon,
  Trash2Icon,
  XIcon,
} from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import { toast } from "sonner"
import {
  type AddableSpuSku,
  COST_CURRENCY_OPTIONS,
  DEFAULT_COST_CURRENCY,
  DEFAULT_MARKUP_MULTIPLIER,
  addOptionDimension,
  addOptionValue,
  addVariantToDraft,
  applyDefaultChannelConfig,
  applyMarkupPricing,
  buildChannelSnapshot,
  computeLocalPrecheck,
  generateSlugHandle,
  getRegionCurrencies,
  getVariantPrice,
  mergeIssues,
  removeOptionDimension,
  removeOptionValue,
  removeVariantFromDraft,
  renameOptionDimension,
  resolveIssueAnchorId,
  resolvePublishImageUrl,
  setVariantOptionValue,
  setVariantPrice,
} from "./publish-utils"
import { SpuPublishLogsPanel } from "./spu-publish-logs-panel"
import { SpuPublishPreview } from "./spu-publish-preview"

type RightTab = "preview" | "issues" | "logs"

interface SpuPublishWorkbenchProps {
  spuCode: string
  shopCode: string
  salesPlatform?: SalesPlatform
  onShopChange?: (nextShopCode: string) => void
}

function toDraft(listing: SpuChannelListingResponse): SaveSpuListingRequest {
  const imageUrls = listing.imageUrls.map((url) => resolvePublishImageUrl(url))
  const rawThumb = listing.thumbnailUrl ? resolvePublishImageUrl(listing.thumbnailUrl) : null
  return {
    title: listing.title,
    subtitle: listing.subtitle ?? "",
    handle: listing.handle,
    description: listing.description,
    targetStatus: listing.targetStatus || "published",
    thumbnailUrl: rawThumb ?? imageUrls[0] ?? null,
    imageUrls,
    options: listing.options.map((o) => ({ title: o.title, values: [...o.values] })),
    channelConfig: {
      ...listing.channelConfig,
      salesChannelIds: [...listing.channelConfig.salesChannelIds],
      categoryIds: [...listing.channelConfig.categoryIds],
    },
    variants: listing.variants.map((v) => ({
      ...v,
      options: { ...v.options },
      prices: v.prices.map((p) => ({ ...p })),
    })),
  }
}

export function SpuPublishWorkbench({
  spuCode,
  shopCode,
  salesPlatform,
  onShopChange,
}: SpuPublishWorkbenchProps) {
  const queryClient = useQueryClient()
  const { data: activeShops } = useActiveShops()
  const { data: listing, isLoading, error } = useSpuListingPrepare(spuCode, shopCode, salesPlatform)
  const {
    data: metadata,
    isFetching: metaFetching,
    refetch: refetchMeta,
  } = usePublishMetadata(shopCode, salesPlatform, true)
  const { data: spu } = useSpu(spuCode)
  const { data: skuDetails } = useSkuDetailsBySpu(spuCode)
  const { data: spuSkus } = useSkusBySpu(spuCode)
  const sellableQuery = useQuery({
    queryKey: ["inventory", "sellable-for-publish", shopCode],
    queryFn: () => listSellableInventory(0, 200, { shopCode }),
    enabled: Boolean(shopCode.trim()),
  })

  const isPublishing = listing?.publishStatus === "PUBLISHING"
  const { data: logs = [], isLoading: logsLoading } = useSpuPublishLogs(listing?.id, isPublishing)

  const saveMutation = useSaveSpuListingDraft()
  const syncSkusMutation = useSyncSpuListingSkus()
  const precheckMutation = usePrecheckSpuListing()
  const publishMutation = usePublishSpuListing()
  const unpublishMutation = useUnpublishSpuListing()
  const retryMutation = useRetryProductPublish()

  const [draft, setDraft] = useState<SaveSpuListingRequest | null>(null)
  const [serverIssues, setServerIssues] = useState<PublishValidationIssue[]>([])
  const [rightTab, setRightTab] = useState<RightTab>("preview")
  const [newImageUrl, setNewImageUrl] = useState("")
  const [newOptionTitle, setNewOptionTitle] = useState("")
  const [costCurrency, setCostCurrency] = useState<string>(DEFAULT_COST_CURRENCY)
  const [markupMultiplier, setMarkupMultiplier] = useState<string>(
    String(DEFAULT_MARKUP_MULTIPLIER),
  )
  const [addSkuOpen, setAddSkuOpen] = useState(false)
  const [assetPickerOpen, setAssetPickerOpen] = useState(false)
  const [brokenImages, setBrokenImages] = useState<Record<string, boolean>>({})
  const [advancedOpen, setAdvancedOpen] = useState(false)
  const [highlightedAnchor, setHighlightedAnchor] = useState<string | null>(null)
  const [retryingRequestId, setRetryingRequestId] = useState<string | null>(null)

  const hydratedKeyRef = useRef<string>("")
  const prevStatusRef = useRef<string | null>(null)
  const defaultAppliedRef = useRef<string>("")
  const removedVariantsRef = useRef<Map<string, PublishVariantDto>>(new Map())
  const pendingRecalcCurrencyRef = useRef<string | null>(null)

  // 当后端返回的 listing 切换到新 SPU/店铺时初始化表单
  useEffect(() => {
    if (!listing) return
    const key = `${listing.id ?? "new"}:${listing.spuCode}:${listing.shopCode}`
    if (hydratedKeyRef.current !== key) {
      hydratedKeyRef.current = key
      defaultAppliedRef.current = ""
      removedVariantsRef.current.clear()
      setDraft(toDraft(listing))
      setServerIssues([])
    }
  }, [listing])

  // 当远端元数据返回后，若销售渠道/运费方案尚未填写则自动预选默认值
  useEffect(() => {
    if (!listing || !metadata || !metadata.reachable) return
    const applyKey = `${listing.id ?? "new"}:${listing.shopCode}`
    if (defaultAppliedRef.current === applyKey) return
    defaultAppliedRef.current = applyKey
    setDraft((prev) => {
      if (!prev) return prev
      const res = applyDefaultChannelConfig(prev.channelConfig, metadata)
      return res.changed ? { ...prev, channelConfig: res.config } : prev
    })
  }, [listing, metadata])

  // 轮询结束状态变化提示
  useEffect(() => {
    if (!listing) return
    const prev = prevStatusRef.current
    prevStatusRef.current = listing.publishStatus
    if (prev === "PUBLISHING" && listing.publishStatus === "PUBLISHED") {
      toast.success("发布成功")
      queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", listing.id] })
    } else if (prev === "PUBLISHING" && listing.publishStatus === "PUBLISH_FAILED") {
      toast.error(listing.lastErrorMessage || "发布失败，请查看记录")
      setRightTab("logs")
      queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", listing.id] })
    } else if (prev === "PUBLISHING" && listing.publishStatus === "UNPUBLISHED") {
      toast.success("商品已下架")
      queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", listing.id] })
    }
  }, [listing, queryClient])

  const allSpuSkus = useMemo<AddableSpuSku[]>(() => {
    if (skuDetails && skuDetails.length > 0) {
      return skuDetails.map((s) => ({
        skuCode: s.skuCode,
        name: s.name,
        price: s.price,
        status: s.status,
        attributes: s.attributes.map((a) => ({ code: a.code, name: a.name, value: a.value })),
      }))
    }
    return (spuSkus ?? []).map((s) => ({
      skuCode: s.skuCode,
      name: s.name ?? s.skuCode,
      price: s.price,
      status: s.status,
      attributes: [],
    }))
  }, [skuDetails, spuSkus])

  const basePriceBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const sku of allSpuSkus) {
      const num = Number(sku.price)
      if (!Number.isNaN(num)) {
        map[sku.skuCode] = num
      }
    }
    return map
  }, [allSpuSkus])

  const importableSpuAttributes = useMemo(() => {
    const map = new Map<
      string,
      { key: string; title: string; enumOptions: string[]; valueBySku: Record<string, string> }
    >()
    const ensure = (title: string) => {
      const norm = title.trim()
      const lower = norm.toLowerCase()
      let entry = map.get(lower)
      if (!entry) {
        entry = { key: lower, title: norm, enumOptions: [], valueBySku: {} }
        map.set(lower, entry)
      }
      return entry
    }
    for (const attr of spu?.resolvedAttributes ?? []) {
      const title = attr.name.trim() || attr.code.trim()
      if (!title) continue
      const entry = ensure(title)
      for (const opt of attr.options ?? []) {
        const trimmed = opt.trim()
        if (trimmed && !entry.enumOptions.includes(trimmed)) {
          entry.enumOptions.push(trimmed)
        }
      }
    }
    for (const sku of allSpuSkus) {
      for (const attr of sku.attributes ?? []) {
        const title = attr.name.trim() || attr.code.trim()
        const val = attr.value.trim()
        if (!title || !val) continue
        const entry = ensure(title)
        entry.valueBySku[sku.skuCode] = val
        if (!entry.enumOptions.includes(val)) {
          entry.enumOptions.push(val)
        }
      }
    }
    return Array.from(map.values())
  }, [spu, allSpuSkus])

  const draftVariantSkuSet = useMemo(
    () => new Set((draft?.variants ?? []).map((v) => v.skuCode)),
    [draft?.variants],
  )

  const availableSkusToAdd = useMemo(
    () => allSpuSkus.filter((s) => !draftVariantSkuSet.has(s.skuCode)),
    [allSpuSkus, draftVariantSkuSet],
  )

  const sellableStockBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const item of sellableQuery.data?.snapshots.content ?? []) {
      map[item.skuCode] = item.sellableQty
    }
    return map
  }, [sellableQuery.data])

  const currencies = useMemo(() => getRegionCurrencies(metadata), [metadata])
  const parsedMultiplier = Number(markupMultiplier)
  const multiplierValid =
    markupMultiplier.trim() !== "" && Number.isFinite(parsedMultiplier) && parsedMultiplier > 0
  const {
    items: fxItems,
    rateByCurrency,
    isLoading: fxLoading,
  } = useResolvedExchangeRates(costCurrency, currencies, Boolean(draft))

  useEffect(() => {
    const pendingCurrency = pendingRecalcCurrencyRef.current
    if (!pendingCurrency || pendingCurrency !== costCurrency || fxLoading || !draft) return
    if (fxItems.length === 0 || !fxItems.every((item) => item.fromCurrency === costCurrency)) return
    pendingRecalcCurrencyRef.current = null
    if (!multiplierValid || Object.keys(rateByCurrency).length === 0) return
    setDraft((prev) =>
      prev
        ? {
            ...prev,
            variants: applyMarkupPricing(
              prev.variants,
              basePriceBySku,
              rateByCurrency,
              parsedMultiplier,
            ),
          }
        : prev,
    )
  }, [
    costCurrency,
    fxLoading,
    fxItems,
    rateByCurrency,
    draft,
    multiplierValid,
    parsedMultiplier,
    basePriceBySku,
  ])

  const channelSnapshot = useMemo(
    () => buildChannelSnapshot(metadata, sellableStockBySku),
    [metadata, sellableStockBySku],
  )

  const localIssues = useMemo(() => {
    if (!draft) return []
    return computeLocalPrecheck(draft, shopCode, metadata, sellableStockBySku)
  }, [draft, shopCode, metadata, sellableStockBySku])

  const allIssues = useMemo(
    () => mergeIssues(localIssues, serverIssues),
    [localIssues, serverIssues],
  )

  const blockingIssues = useMemo(() => allIssues.filter((i) => i.severity === "ERROR"), [allIssues])
  const warningIssues = useMemo(
    () => allIssues.filter((i) => i.severity === "WARNING"),
    [allIssues],
  )

  const selectedCount = draft ? draft.variants.filter((v) => v.selected).length : 0

  function focusIssue(issue: PublishValidationIssue) {
    const anchorId = resolveIssueAnchorId(issue)
    setHighlightedAnchor(anchorId)
    const el = document.getElementById(anchorId)
    if (el) {
      el.scrollIntoView({ behavior: "smooth", block: "center" })
      if ("focus" in el && typeof (el as HTMLElement).focus === "function") {
        ;(el as HTMLElement).focus({ preventScroll: true })
      }
    }
    window.setTimeout(() => {
      setHighlightedAnchor((curr) => (curr === anchorId ? null : curr))
    }, 1800)
  }

  function handleAddImage() {
    const url = resolvePublishImageUrl(newImageUrl)
    if (!url || !draft) return
    if (draft.imageUrls.includes(url)) {
      toast.error("该图片地址已存在")
      return
    }
    setDraft({
      ...draft,
      thumbnailUrl: draft.thumbnailUrl || url,
      imageUrls: [...draft.imageUrls, url],
    })
    setNewImageUrl("")
  }

  function handleMoveImage(index: number, delta: number) {
    if (!draft) return
    const nextIdx = index + delta
    if (nextIdx < 0 || nextIdx >= draft.imageUrls.length) return
    const nextUrls = [...draft.imageUrls]
    const [moved] = nextUrls.splice(index, 1)
    nextUrls.splice(nextIdx, 0, moved)
    setDraft({ ...draft, imageUrls: nextUrls })
  }

  function handleRemoveImage(url: string) {
    if (!draft) return
    const nextUrls = draft.imageUrls.filter((u) => u !== url)
    const nextThumb = draft.thumbnailUrl === url ? (nextUrls[0] ?? null) : draft.thumbnailUrl
    setDraft({ ...draft, imageUrls: nextUrls, thumbnailUrl: nextThumb })
  }

  function normalizeDraftImages(src: SaveSpuListingRequest): SaveSpuListingRequest {
    const imageUrls = src.imageUrls.map((u) => resolvePublishImageUrl(u)).filter(Boolean)
    const thumbnailUrl = src.thumbnailUrl
      ? resolvePublishImageUrl(src.thumbnailUrl)
      : (imageUrls[0] ?? null)
    return { ...src, imageUrls, thumbnailUrl }
  }

  async function handleSaveDraft(): Promise<SpuChannelListingResponse | null> {
    if (!listing?.id || !draft) return null
    try {
      const normalized = normalizeDraftImages(draft)
      const saved = await saveMutation.mutateAsync({ id: listing.id, body: normalized })
      const precheck = await precheckMutation.mutateAsync({
        id: listing.id,
        channelSnapshot,
      })
      setServerIssues(precheck.issues)
      toast.success("草稿已保存")
      return saved
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
      return null
    }
  }

  async function handleSyncSkus() {
    if (!listing?.id || !draft) return
    try {
      // 先保存当前未落库的表单编辑（如售价、渠道配置、标题），避免同步后丢失
      await saveMutation.mutateAsync({ id: listing.id, body: draft })
      const synced = await syncSkusMutation.mutateAsync(listing.id)
      removedVariantsRef.current.clear()
      setDraft(toDraft(synced))
      const precheck = await precheckMutation.mutateAsync({
        id: listing.id,
        channelSnapshot,
      })
      setServerIssues(precheck.issues)
      toast.success("已同步最新 SKU 与规格")
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  function handleAddCustomOption() {
    if (!draft) return
    const title = newOptionTitle.trim()
    if (!title) return
    if (draft.options.some((o) => o.title.trim().toLowerCase() === title.toLowerCase())) {
      toast.error(`属性「${title}」已存在`)
      return
    }
    setDraft(addOptionDimension(draft, title))
    setNewOptionTitle("")
  }

  function handleImportSpuAttribute(attr: {
    title: string
    enumOptions: string[]
    valueBySku: Record<string, string>
  }) {
    if (!draft) return
    setDraft(addOptionDimension(draft, attr.title, attr.enumOptions, attr.valueBySku))
  }

  function handleRenameOption(oldTitle: string, nextTitle: string): boolean {
    if (!draft) return false
    const trimmed = nextTitle.trim()
    if (!trimmed || trimmed === oldTitle) return false
    const conflict = draft.options.some(
      (o) =>
        o.title.trim().toLowerCase() === trimmed.toLowerCase() &&
        o.title.trim().toLowerCase() !== oldTitle.trim().toLowerCase(),
    )
    if (conflict) {
      toast.error(`属性「${trimmed}」已存在`)
      return false
    }
    setDraft(renameOptionDimension(draft, oldTitle, trimmed))
    return true
  }

  function handleRemoveVariant(variant: PublishVariantDto) {
    if (!draft) return
    removedVariantsRef.current.set(variant.skuCode, {
      ...variant,
      options: { ...variant.options },
      prices: variant.prices.map((p) => ({ ...p })),
    })
    setDraft(removeVariantFromDraft(draft, variant.skuCode))
  }

  function handleAddSkuBack(sku: AddableSpuSku) {
    if (!draft) return
    const cached = removedVariantsRef.current.get(sku.skuCode)
    const defaultCurrency = currencies[0] ?? "USD"
    setDraft(addVariantToDraft(draft, sku, cached, defaultCurrency))
    removedVariantsRef.current.delete(sku.skuCode)
  }

  function handleAddAllSkusBack() {
    if (!draft || availableSkusToAdd.length === 0) return
    const defaultCurrency = currencies[0] ?? "USD"
    let nextDraft = draft
    for (const sku of availableSkusToAdd) {
      const cached = removedVariantsRef.current.get(sku.skuCode)
      nextDraft = addVariantToDraft(nextDraft, sku, cached, defaultCurrency)
      removedVariantsRef.current.delete(sku.skuCode)
    }
    setDraft(nextDraft)
    setAddSkuOpen(false)
  }

  async function handlePublish() {
    if (!listing?.id || !draft) return
    try {
      const normalized = normalizeDraftImages(draft)
      await saveMutation.mutateAsync({ id: listing.id, body: normalized })
      const precheck = await precheckMutation.mutateAsync({
        id: listing.id,
        channelSnapshot,
      })
      setServerIssues(precheck.issues)
      if (!precheck.publishable) {
        setRightTab("issues")
        toast.error(`还有 ${precheck.blockingCount} 项阻断问题待处理`)
        return
      }
      await publishMutation.mutateAsync({ id: listing.id, channelSnapshot })
      toast.success("已提交发布任务")
      setRightTab("logs")
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  async function handleUnpublish() {
    if (!listing?.id) return
    try {
      await unpublishMutation.mutateAsync(listing.id)
      toast.success("已提交下架任务")
      setRightTab("logs")
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  async function handleRetry(publishRequestId: string) {
    setRetryingRequestId(publishRequestId)
    try {
      await retryMutation.mutateAsync(publishRequestId)
      toast.success("已重新发起刊登")
      await queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", listing?.id] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setRetryingRequestId(null)
    }
  }

  if (isLoading || !draft) return <B2DetailSkeleton cards={6} />
  if (error || !listing) {
    return <B2ErrorCard message={(error as Error | null)?.message} />
  }

  const busy =
    isPublishing ||
    saveMutation.isPending ||
    syncSkusMutation.isPending ||
    precheckMutation.isPending ||
    publishMutation.isPending ||
    unpublishMutation.isPending

  const basicComplete = draft.title.trim().length > 0 && !localIssues.some((i) => i.scope === "SPU")
  const imagesComplete = !localIssues.some((i) => i.scope === "IMAGES")
  const variantIssueCount = allIssues.filter(
    (i) => i.scope === "VARIANT" && i.severity === "ERROR",
  ).length
  const channelIssueCount = allIssues.filter(
    (i) => i.scope === "CHANNEL_CONFIG" && i.severity === "ERROR",
  ).length

  return (
    <div className="space-y-4">
      {/* 顶栏 */}
      <div className="bg-card sticky top-0 z-10 flex flex-wrap items-center justify-between gap-3 rounded-xl border px-4 py-3 shadow-xs">
        <div className="flex min-w-0 flex-wrap items-center gap-2.5">
          <Link
            to="/goods/spus/$code"
            params={{ code: spuCode }}
            className="text-muted-foreground hover:text-foreground inline-flex items-center gap-1 text-xs"
          >
            <ArrowLeftIcon className="size-3.5" />
            返回 SPU
          </Link>
          <span className="text-muted-foreground">/</span>
          <span className="font-mono text-sm font-semibold">{spuCode}</span>
          <span className="max-w-52 truncate text-sm font-medium">{draft.title || "未命名"}</span>
          <B2Badge status={listing.publishStatus} labels={SpuPublishStatusLabels} />
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {activeShops && activeShops.length > 0 && onShopChange ? (
            <select
              aria-label="目标店铺"
              value={shopCode}
              onChange={(e) => onShopChange(e.target.value)}
              className="bg-background h-8 rounded-lg border px-2 font-mono text-xs"
            >
              {activeShops.map((s) => (
                <option key={s.shopCode} value={s.shopCode}>
                  {s.shopCode}
                </option>
              ))}
            </select>
          ) : (
            <span className="bg-muted/60 rounded-md border px-2 py-1 font-mono text-xs">
              {shopCode}
            </span>
          )}

          <button
            type="button"
            onClick={() => refetchMeta()}
            className={cn(
              "inline-flex h-8 items-center gap-1.5 rounded-lg border px-2.5 text-xs font-medium",
              metadata?.reachable
                ? "border-emerald-200 bg-emerald-50 text-emerald-700"
                : "border-red-200 bg-red-50 text-red-700",
            )}
            title="刷新渠道配置"
          >
            <span
              className={cn(
                "size-1.5 rounded-full",
                metadata?.reachable ? "bg-emerald-500" : "bg-red-500",
              )}
            />
            {metadata?.reachable ? "已连接" : "未连接"}
            <RefreshCwIcon className={cn("size-3", metaFetching && "animate-spin")} />
          </button>

          <button
            type="button"
            onClick={() => setRightTab("issues")}
            className={cn(
              "inline-flex h-8 items-center gap-1 rounded-full px-3 text-xs font-semibold",
              blockingIssues.length > 0
                ? "bg-red-50 text-red-700"
                : warningIssues.length > 0
                  ? "bg-amber-50 text-amber-700"
                  : "bg-emerald-50 text-emerald-700",
            )}
          >
            {blockingIssues.length > 0
              ? `${blockingIssues.length} 项待完善`
              : warningIssues.length > 0
                ? `${warningIssues.length} 项提醒`
                : "可发布"}
          </button>

          <Button
            type="button"
            size="sm"
            variant="outline"
            className="gap-1.5 rounded-lg"
            disabled={busy}
            onClick={handleSaveDraft}
          >
            <SaveIcon className="size-3.5" />
            保存草稿
          </Button>

          {listing.externalProductId && listing.publishStatus === "PUBLISHED" && (
            <ConfirmActionButton
              label="下架"
              variant="outline"
              pending={unpublishMutation.isPending}
              disabled={busy}
              confirmTitle="确认下架商品？"
              confirmDescription="下架后外部平台商品状态将改为草稿，不会删除历史订单记录。"
              onConfirm={handleUnpublish}
            />
          )}

          <Button
            type="button"
            size="sm"
            className="gap-1.5 rounded-lg"
            disabled={busy || blockingIssues.length > 0}
            onClick={handlePublish}
          >
            {isPublishing || publishMutation.isPending ? (
              <Loader2Icon className="size-3.5 animate-spin" />
            ) : (
              <SendIcon className="size-3.5" />
            )}
            {isPublishing ? "发布中…" : "发布到渠道"}
          </Button>
        </div>
      </div>

      {/* 失败摘要条 */}
      {listing.publishStatus === "PUBLISH_FAILED" && listing.lastErrorMessage && (
        <div className="flex items-center justify-between gap-3 rounded-xl border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-700">
          <div className="flex min-w-0 items-center gap-2">
            <AlertCircleIcon className="size-4 shrink-0" />
            <span className="truncate font-medium">{listing.lastErrorMessage}</span>
          </div>
          <Button
            type="button"
            size="sm"
            variant="outline"
            className="h-7 shrink-0 border-red-200 bg-white text-xs text-red-700 hover:bg-red-100"
            onClick={() => setRightTab("logs")}
          >
            查看记录
          </Button>
        </div>
      )}

      {/* 双栏工作台 */}
      <div className="grid gap-5 xl:grid-cols-[minmax(0,1fr)_400px]">
        {/* 左栏 4 分区表单 */}
        <div className="space-y-4">
          {/* 1. 商品信息 */}
          <section className="bg-card space-y-4 rounded-xl border p-5">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold">商品信息</h2>
              <span
                className={cn(
                  "rounded-full px-2 py-0.5 text-[11px] font-semibold",
                  basicComplete ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-700",
                )}
              >
                {basicComplete ? "完整" : "待补充"}
              </span>
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="space-y-1.5 sm:col-span-2">
                <label htmlFor="field-title" className="text-xs font-medium">
                  商品标题 <span className="text-red-500">*</span>
                </label>
                <Input
                  id="field-title"
                  value={draft.title}
                  onChange={(e) => setDraft({ ...draft, title: e.target.value })}
                  className={cn(highlightedAnchor === "field-title" && "ring-2 ring-red-400")}
                  placeholder="输入展示给买家的商品标题"
                />
              </div>

              <div className="space-y-1.5">
                <label htmlFor="field-subtitle" className="text-xs font-medium">
                  副标题
                </label>
                <Input
                  id="field-subtitle"
                  value={draft.subtitle ?? ""}
                  onChange={(e) => setDraft({ ...draft, subtitle: e.target.value })}
                  placeholder="可选"
                />
              </div>

              <div className="space-y-1.5">
                <label htmlFor="field-handle" className="text-xs font-medium">
                  链接标识 <span className="text-red-500">*</span>
                </label>
                <div className="flex gap-1.5">
                  <Input
                    id="field-handle"
                    value={draft.handle}
                    onChange={(e) => setDraft({ ...draft, handle: e.target.value })}
                    className={cn(
                      "font-mono text-xs",
                      highlightedAnchor === "field-handle" && "ring-2 ring-red-400",
                    )}
                    placeholder="lowercase-with-hyphens"
                  />
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="h-9 shrink-0 rounded-md px-3 text-xs"
                    onClick={() =>
                      setDraft({ ...draft, handle: generateSlugHandle(shopCode, spuCode) })
                    }
                  >
                    生成
                  </Button>
                </div>
              </div>

              <div className="space-y-1.5 sm:col-span-2">
                <label htmlFor="field-description" className="text-xs font-medium">
                  商品描述
                </label>
                <textarea
                  id="field-description"
                  rows={3}
                  value={draft.description}
                  onChange={(e) => setDraft({ ...draft, description: e.target.value })}
                  className="bg-background focus-visible:ring-ring w-full rounded-md border px-3 py-2 text-sm outline-none focus-visible:ring-2"
                  placeholder="输入商品详情介绍"
                />
              </div>
            </div>
          </section>

          {/* 2. 商品图片 */}
          <section
            id="field-images"
            className={cn(
              "bg-card space-y-3 rounded-xl border p-5",
              highlightedAnchor === "field-images" && "ring-2 ring-red-400",
            )}
          >
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold">商品图片</h2>
              <span
                className={cn(
                  "rounded-full px-2 py-0.5 text-[11px] font-semibold",
                  imagesComplete ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-700",
                )}
              >
                {imagesComplete ? `${draft.imageUrls.length} 张` : "存在无效地址"}
              </span>
            </div>

            {draft.imageUrls.length > 0 && (
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4 md:grid-cols-5">
                {draft.imageUrls.map((url, idx) => {
                  const isMain = (draft.thumbnailUrl || draft.imageUrls[0]) === url
                  return (
                    <div
                      key={url}
                      className={cn(
                        "group relative overflow-hidden rounded-lg border",
                        isMain && "border-primary ring-primary/30 ring-2",
                      )}
                    >
                      <div className="bg-muted/40 flex aspect-square items-center justify-center">
                        {brokenImages[url] ? (
                          <div className="text-muted-foreground flex flex-col items-center gap-1 text-[10px]">
                            <ImageOffIcon className="size-4" />
                            <span>加载失败</span>
                          </div>
                        ) : (
                          <img
                            src={url}
                            alt=""
                            className="size-full object-cover"
                            onError={() => setBrokenImages((prev) => ({ ...prev, [url]: true }))}
                          />
                        )}
                      </div>
                      {isMain && (
                        <span className="bg-primary text-primary-foreground absolute top-1 left-1 rounded px-1.5 py-0.5 text-[10px] font-semibold">
                          主图
                        </span>
                      )}
                      <div className="bg-background/95 flex items-center justify-between border-t px-1 py-0.5">
                        <button
                          type="button"
                          title="设为主图"
                          onClick={() => setDraft({ ...draft, thumbnailUrl: url })}
                          className="text-muted-foreground hover:text-primary p-1"
                        >
                          <StarIcon
                            className={cn("size-3", isMain && "fill-primary text-primary")}
                          />
                        </button>
                        <div className="flex items-center">
                          <button
                            type="button"
                            title="左移"
                            disabled={idx === 0}
                            onClick={() => handleMoveImage(idx, -1)}
                            className="text-muted-foreground hover:text-foreground p-0.5 disabled:opacity-30"
                          >
                            <ChevronLeftIcon className="size-3" />
                          </button>
                          <button
                            type="button"
                            title="右移"
                            disabled={idx === draft.imageUrls.length - 1}
                            onClick={() => handleMoveImage(idx, 1)}
                            className="text-muted-foreground hover:text-foreground p-0.5 disabled:opacity-30"
                          >
                            <ChevronRightIcon className="size-3" />
                          </button>
                          <button
                            type="button"
                            title="删除"
                            onClick={() => handleRemoveImage(url)}
                            className="text-muted-foreground p-0.5 hover:text-red-600"
                          >
                            <Trash2Icon className="size-3" />
                          </button>
                        </div>
                      </div>
                    </div>
                  )
                })}
              </div>
            )}

            <div className="flex gap-2">
              <Input
                value={newImageUrl}
                onChange={(e) => setNewImageUrl(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") {
                    e.preventDefault()
                    handleAddImage()
                  }
                }}
                placeholder="粘贴图片地址 (https://...)"
                className="text-xs"
              />
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-9 shrink-0 rounded-md px-3 text-xs"
                onClick={handleAddImage}
              >
                添加
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-9 shrink-0 gap-1 rounded-md px-3 text-xs"
                onClick={() => setAssetPickerOpen(true)}
              >
                <ImagePlusIcon className="size-3.5" />
                上传 / 素材库
              </Button>
            </div>
          </section>

          {/* 3. 平台属性维度 & 规格与价格 */}
          <section id="field-variants-section" className="bg-card space-y-4 rounded-xl border p-5">
            <div
              id="field-options-section"
              className={cn(
                "bg-muted/25 space-y-3 rounded-lg border p-3.5",
                highlightedAnchor === "field-options-section" && "ring-2 ring-red-400",
              )}
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h3 className="text-xs font-bold">平台属性维度</h3>
                  <p className="text-muted-foreground text-[11px]">
                    用于 Medusa 前台选项展示，可自由增删改名属性与属性值，不影响 Waves 内部属性
                  </p>
                </div>
                <span className="text-muted-foreground font-mono text-[11px]">
                  {draft.options.length} 个维度
                </span>
              </div>

              {importableSpuAttributes.length > 0 && (
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className="text-muted-foreground text-[11px]">从 SPU 属性导入：</span>
                  {importableSpuAttributes.map((attr) => {
                    const imported = draft.options.some(
                      (o) => o.title.trim().toLowerCase() === attr.key,
                    )
                    return (
                      <button
                        key={attr.key}
                        type="button"
                        disabled={imported}
                        onClick={() => handleImportSpuAttribute(attr)}
                        className={cn(
                          "inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] font-medium transition-colors",
                          imported
                            ? "border-emerald-200 bg-emerald-50 text-emerald-700"
                            : "bg-background hover:border-primary hover:text-primary",
                        )}
                      >
                        {imported ? (
                          <CheckIcon className="size-3" />
                        ) : (
                          <PlusIcon className="size-3" />
                        )}
                        {attr.title}
                      </button>
                    )
                  })}
                </div>
              )}

              {draft.options.length === 0 ? (
                <div className="text-muted-foreground rounded-md border border-dashed px-3 py-2 text-[11px]">
                  {selectedCount > 1
                    ? "当前勾选了多个 SKU，请至少添加一个属性名以区分规格"
                    : "未配置属性维度，单变体刊登将自动使用默认选项 Default"}
                </div>
              ) : (
                <div className="space-y-2">
                  {draft.options.map((opt) => {
                    const matchedAttr = importableSpuAttributes.find(
                      (a) => a.key === opt.title.trim().toLowerCase(),
                    )
                    const suggestions = (matchedAttr?.enumOptions ?? []).filter(
                      (v) => !opt.values.includes(v),
                    )
                    return (
                      <OptionDimensionCard
                        key={opt.title}
                        option={opt}
                        suggestions={suggestions}
                        onRename={(newTitle) => handleRenameOption(opt.title, newTitle)}
                        onAddValue={(raw) =>
                          setDraft((prev) => (prev ? addOptionValue(prev, opt.title, raw) : prev))
                        }
                        onRemoveValue={(val) =>
                          setDraft((prev) =>
                            prev ? removeOptionValue(prev, opt.title, val) : prev,
                          )
                        }
                        onRemove={() =>
                          setDraft((prev) => (prev ? removeOptionDimension(prev, opt.title) : prev))
                        }
                      />
                    )
                  })}
                </div>
              )}

              <div className="flex gap-2">
                <Input
                  aria-label="新属性名"
                  value={newOptionTitle}
                  onChange={(e) => setNewOptionTitle(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault()
                      handleAddCustomOption()
                    }
                  }}
                  placeholder="输入自定义属性名（如 Color、Size、Pack）"
                  className="bg-background h-8 text-xs"
                />
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="h-8 shrink-0 gap-1 rounded-md px-3 text-xs"
                  disabled={!newOptionTitle.trim()}
                  onClick={handleAddCustomOption}
                >
                  <PlusIcon className="size-3.5" />
                  添加属性
                </Button>
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h2 className="text-sm font-bold">规格与价格</h2>
                <span className="text-muted-foreground font-mono text-xs">
                  {selectedCount}/{draft.variants.length}
                </span>
                {variantIssueCount > 0 && (
                  <span className="rounded-full bg-red-50 px-2 py-0.5 text-[11px] font-semibold text-red-700">
                    {variantIssueCount} 待补
                  </span>
                )}
              </div>
              <div className="flex flex-wrap gap-1.5">
                <Popover open={addSkuOpen} onOpenChange={setAddSkuOpen}>
                  <PopoverTrigger asChild>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 gap-1 rounded-md px-2.5 text-xs"
                      disabled={busy || availableSkusToAdd.length === 0}
                      title={
                        availableSkusToAdd.length === 0
                          ? "已包含全部 SKU"
                          : "将已移除或新增的 SKU 重新加入列表"
                      }
                    >
                      <PlusIcon className="size-3" />
                      {availableSkusToAdd.length > 0
                        ? `添加 SKU (${availableSkusToAdd.length})`
                        : "添加 SKU"}
                    </Button>
                  </PopoverTrigger>
                  <PopoverContent align="end" className="w-72 p-2">
                    <div className="mb-2 flex items-center justify-between px-1">
                      <span className="text-xs font-semibold">可添加 SKU</span>
                      {availableSkusToAdd.length > 1 && (
                        <button
                          type="button"
                          onClick={handleAddAllSkusBack}
                          className="text-primary text-[11px] font-medium hover:underline"
                        >
                          全部添加
                        </button>
                      )}
                    </div>
                    <div className="max-h-56 space-y-1 overflow-y-auto">
                      {availableSkusToAdd.map((sku) => (
                        <button
                          key={sku.skuCode}
                          type="button"
                          onClick={() => handleAddSkuBack(sku)}
                          className="hover:bg-accent flex w-full items-center justify-between gap-2 rounded-md px-2 py-1.5 text-left text-xs"
                        >
                          <div className="min-w-0">
                            <div className="truncate font-mono font-medium">{sku.skuCode}</div>
                            <div className="text-muted-foreground truncate text-[11px]">
                              {sku.name}
                            </div>
                          </div>
                          <span className="text-muted-foreground shrink-0 font-mono text-[11px]">
                            {sku.price}
                          </span>
                        </button>
                      ))}
                    </div>
                  </PopoverContent>
                </Popover>
                <ConfirmActionButton
                  label="同步 SKU 规格"
                  variant="outline"
                  className="h-7 rounded-md px-2.5 text-xs"
                  pending={syncSkusMutation.isPending}
                  disabled={busy}
                  confirmTitle="确认从主数据同步 SKU 与规格？"
                  confirmDescription="同步将重新拉取当前 SPU 下的全部 SKU，并清空你在本页自定义的属性名与属性值配置；已填写的平台 SKU、售价与渠道配置会保留。"
                  confirmLabel="确认同步"
                  onConfirm={handleSyncSkus}
                />
              </div>
            </div>

            {/* 加价倍率与实时汇率联动栏 */}
            <div className="bg-muted/30 flex flex-wrap items-center gap-3 rounded-lg border px-3 py-2 text-xs">
              <div className="flex items-center gap-1.5">
                <label htmlFor="cost-currency-select" className="text-muted-foreground shrink-0">
                  原价币种
                </label>
                <select
                  id="cost-currency-select"
                  aria-label="原价币种"
                  value={costCurrency}
                  onChange={(e) => {
                    const nextCurrency = e.target.value
                    setCostCurrency(nextCurrency)
                    pendingRecalcCurrencyRef.current = nextCurrency
                  }}
                  className="bg-background h-7 rounded-md border px-2 font-mono text-xs"
                >
                  {COST_CURRENCY_OPTIONS.map((cur) => (
                    <option key={cur} value={cur}>
                      {cur}
                    </option>
                  ))}
                </select>
              </div>
              <div className="flex items-center gap-1.5">
                <label htmlFor="markup-multiplier-input" className="text-muted-foreground shrink-0">
                  加价倍率
                </label>
                <Input
                  id="markup-multiplier-input"
                  aria-label="加价倍率"
                  type="number"
                  min={0.01}
                  step="0.1"
                  value={markupMultiplier}
                  onChange={(e) => {
                    const raw = e.target.value
                    setMarkupMultiplier(raw)
                    const nextMultiplier = Number(raw)
                    if (
                      raw.trim() !== "" &&
                      Number.isFinite(nextMultiplier) &&
                      nextMultiplier > 0 &&
                      Object.keys(rateByCurrency).length > 0
                    ) {
                      setDraft({
                        ...draft,
                        variants: applyMarkupPricing(
                          draft.variants,
                          basePriceBySku,
                          rateByCurrency,
                          nextMultiplier,
                        ),
                      })
                    }
                  }}
                  className="bg-background h-7 w-20 font-mono text-xs"
                />
                <span className="text-muted-foreground">×</span>
              </div>
              <Button
                type="button"
                size="sm"
                variant="outline"
                className="h-7 rounded-md px-2.5 text-xs"
                disabled={fxLoading || !multiplierValid || Object.keys(rateByCurrency).length === 0}
                onClick={() =>
                  setDraft({
                    ...draft,
                    variants: applyMarkupPricing(
                      draft.variants,
                      basePriceBySku,
                      rateByCurrency,
                      parsedMultiplier,
                    ),
                  })
                }
              >
                按倍率重算
              </Button>
              <div className="flex flex-wrap items-center gap-1.5">
                {fxLoading ? (
                  <span className="text-muted-foreground inline-flex items-center gap-1">
                    <Loader2Icon className="size-3 animate-spin" />
                    汇率加载中…
                  </span>
                ) : (
                  fxItems.map((item) =>
                    item.rate != null ? (
                      <span
                        key={item.toCurrency}
                        title={
                          item.effectiveDate
                            ? `生效日期：${item.effectiveDate}${item.triangulated ? "（经 CNY 换算）" : ""}`
                            : undefined
                        }
                        className="bg-background rounded border px-2 py-0.5 font-mono text-[11px]"
                      >
                        1 {item.fromCurrency} = {item.rate} {item.toCurrency}
                        {item.triangulated ? " (经CNY)" : ""}
                      </span>
                    ) : (
                      <span
                        key={item.toCurrency}
                        title={item.error ?? undefined}
                        className="rounded border border-amber-300 bg-amber-50 px-2 py-0.5 text-[11px] text-amber-800"
                      >
                        缺少 {item.fromCurrency}→{item.toCurrency} 汇率
                      </span>
                    ),
                  )
                )}
              </div>
              <span className="text-muted-foreground ml-auto text-[11px]">
                售价 = SKU 基准价 × 汇率 × 加价倍率
              </span>
            </div>

            <div className="overflow-x-auto rounded-lg border">
              <table className="w-full text-xs">
                <thead className="bg-muted/50 border-b">
                  <tr>
                    <th className="w-9 px-2 py-2 text-center">选</th>
                    <th className="min-w-36 px-2 py-2 text-left font-semibold">平台 SKU</th>
                    {draft.options.length > 0 ? (
                      draft.options.map((opt) => (
                        <th key={opt.title} className="min-w-28 px-2 py-2 text-left font-semibold">
                          {opt.title}
                        </th>
                      ))
                    ) : (
                      <th className="px-2 py-2 text-left font-semibold">SKU 名称</th>
                    )}
                    {currencies.map((cur) => (
                      <th key={cur} className="w-24 px-2 py-2 text-left font-mono font-semibold">
                        {cur}
                      </th>
                    ))}
                    <th className="w-16 px-2 py-2 text-right font-semibold">库存</th>
                    <th className="w-12 px-2 py-2 text-center font-semibold">操作</th>
                  </tr>
                </thead>
                <tbody>
                  {draft.variants.length === 0 ? (
                    <tr>
                      <td
                        colSpan={4 + Math.max(1, draft.options.length) + currencies.length}
                        className="text-muted-foreground px-4 py-6 text-center"
                      >
                        {availableSkusToAdd.length > 0
                          ? "当前列表为空，可点击上方「添加 SKU」重新加入"
                          : "当前 SPU 暂无 SKU"}
                      </td>
                    </tr>
                  ) : (
                    draft.variants.map((v, idx) => {
                      const rowAnchor = `variant-row-${v.skuCode}`
                      const stock = sellableStockBySku[v.skuCode]
                      return (
                        <tr
                          key={v.skuCode}
                          id={rowAnchor}
                          className={cn(
                            "border-b last:border-b-0",
                            !v.selected && "opacity-55",
                            highlightedAnchor === rowAnchor && "bg-red-50/70 ring-1 ring-red-400",
                          )}
                        >
                          <td className="px-2 py-2 text-center">
                            <Checkbox
                              checked={v.selected}
                              aria-label={`选择变体 ${v.skuCode}`}
                              onCheckedChange={(checked) => {
                                const isChecked = checked === true
                                const next = [...draft.variants]
                                next[idx] = {
                                  ...v,
                                  selected: isChecked,
                                  platformSku:
                                    isChecked && !v.platformSku.trim() ? v.skuCode : v.platformSku,
                                }
                                setDraft({ ...draft, variants: next })
                              }}
                            />
                          </td>
                          <td className="px-2 py-2">
                            <Input
                              aria-label={`${v.skuCode} 平台 SKU`}
                              value={v.platformSku}
                              onChange={(e) => {
                                const next = [...draft.variants]
                                next[idx] = { ...v, platformSku: e.target.value }
                                setDraft({ ...draft, variants: next })
                              }}
                              className="h-7 font-mono text-xs"
                            />
                            <div className="mt-0.5 flex items-center justify-between gap-1 text-[10px]">
                              <span className="text-muted-foreground truncate font-mono">
                                SKU: {v.skuCode}
                              </span>
                              {!v.platformSku.trim() && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    const next = [...draft.variants]
                                    next[idx] = { ...v, platformSku: v.skuCode }
                                    setDraft({ ...draft, variants: next })
                                  }}
                                  className="text-primary shrink-0 font-medium hover:underline"
                                >
                                  恢复
                                </button>
                              )}
                            </div>
                          </td>
                          {draft.options.length > 0 ? (
                            draft.options.map((opt) => (
                              <td key={opt.title} className="px-2 py-2">
                                <VariantOptionValueCell
                                  skuCode={v.skuCode}
                                  optionTitle={opt.title}
                                  optionValues={opt.values}
                                  currentValue={v.options[opt.title] ?? ""}
                                  onChange={(val) =>
                                    setDraft((prev) =>
                                      prev
                                        ? setVariantOptionValue(prev, v.skuCode, opt.title, val)
                                        : prev,
                                    )
                                  }
                                />
                              </td>
                            ))
                          ) : (
                            <td className="px-2 py-2">
                              <div className="font-medium">{v.variantTitle || v.skuCode}</div>
                            </td>
                          )}
                          {currencies.map((cur) => (
                            <td key={cur} className="px-2 py-2">
                              <Input
                                aria-label={`${v.skuCode} ${cur} 售价`}
                                type="number"
                                min="0"
                                step="0.01"
                                value={getVariantPrice(v, cur)}
                                onChange={(e) => {
                                  const next = [...draft.variants]
                                  next[idx] = setVariantPrice(v, cur, e.target.value)
                                  setDraft({ ...draft, variants: next })
                                }}
                                placeholder="—"
                                className="h-7 font-mono text-xs"
                              />
                            </td>
                          ))}
                          <td
                            className={cn(
                              "px-2 py-2 text-right font-mono",
                              stock === 0 && "font-semibold text-amber-700",
                            )}
                          >
                            {stock == null ? "—" : stock}
                          </td>
                          <td className="px-2 py-2 text-center">
                            <button
                              type="button"
                              aria-label={`移除变体 ${v.skuCode}`}
                              title="从当前刊登列表移除（可通过「添加 SKU」加回）"
                              onClick={() => handleRemoveVariant(v)}
                              className="text-muted-foreground rounded p-1 hover:bg-red-50 hover:text-red-600"
                            >
                              <Trash2Icon className="size-3.5" />
                            </button>
                          </td>
                        </tr>
                      )
                    })
                  )}
                </tbody>
              </table>
            </div>
          </section>

          {/* 4. 渠道设置 */}
          <section id="field-channel-section" className="bg-card space-y-4 rounded-xl border p-5">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold">渠道设置</h2>
              <span
                className={cn(
                  "rounded-full px-2 py-0.5 text-[11px] font-semibold",
                  channelIssueCount === 0
                    ? "bg-emerald-50 text-emerald-700"
                    : "bg-red-50 text-red-700",
                )}
              >
                {channelIssueCount === 0 ? "完整" : `${channelIssueCount} 待补`}
              </span>
            </div>

            <div className="grid gap-4 sm:grid-cols-2">
              <div className="space-y-1.5 sm:col-span-2">
                <div className="text-xs font-medium">上架方式</div>
                <div className="flex gap-4 text-xs">
                  <label className="inline-flex cursor-pointer items-center gap-1.5">
                    <input
                      type="radio"
                      name="targetStatus"
                      checked={draft.targetStatus !== "draft"}
                      onChange={() => setDraft({ ...draft, targetStatus: "published" })}
                    />
                    立即上架
                  </label>
                  <label className="inline-flex cursor-pointer items-center gap-1.5">
                    <input
                      type="radio"
                      name="targetStatus"
                      checked={draft.targetStatus === "draft"}
                      onChange={() => setDraft({ ...draft, targetStatus: "draft" })}
                    />
                    存为草稿
                  </label>
                </div>
              </div>

              <div
                id="field-sales-channels"
                className={cn(
                  "space-y-1.5 rounded-lg p-1",
                  highlightedAnchor === "field-sales-channels" && "ring-2 ring-red-400",
                )}
              >
                <div className="text-xs font-medium">
                  销售渠道 <span className="text-red-500">*</span>
                </div>
                {(metadata?.salesChannels ?? []).length === 0 ? (
                  <div className="text-muted-foreground text-xs">
                    {metadata?.reachable ? "暂无可用销售渠道" : "未连接渠道，请先检查店铺配置"}
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {metadata?.salesChannels.map((sc) => {
                      const checked = draft.channelConfig.salesChannelIds.includes(sc.id)
                      const checkboxId = `sales-channel-${sc.id}`
                      return (
                        <div
                          key={sc.id}
                          className={cn(
                            "flex items-center gap-2 rounded-md border px-2.5 py-1.5 text-xs",
                            sc.disabled && "opacity-60",
                          )}
                        >
                          <Checkbox
                            id={checkboxId}
                            checked={checked}
                            disabled={sc.disabled}
                            onCheckedChange={(val) => {
                              const ids =
                                val === true
                                  ? [...draft.channelConfig.salesChannelIds, sc.id]
                                  : draft.channelConfig.salesChannelIds.filter((i) => i !== sc.id)
                              setDraft({
                                ...draft,
                                channelConfig: { ...draft.channelConfig, salesChannelIds: ids },
                              })
                            }}
                          />
                          <label htmlFor={checkboxId} className="cursor-pointer">
                            {sc.name}
                          </label>
                          {sc.disabled && (
                            <span className="text-muted-foreground ml-auto text-[10px]">
                              已停用
                            </span>
                          )}
                        </div>
                      )
                    })}
                  </div>
                )}
              </div>

              <div className="space-y-1.5">
                <label htmlFor="field-shipping-profile" className="text-xs font-medium">
                  运费方案 <span className="text-red-500">*</span>
                </label>
                <select
                  id="field-shipping-profile"
                  value={draft.channelConfig.shippingProfileId ?? ""}
                  onChange={(e) =>
                    setDraft({
                      ...draft,
                      channelConfig: {
                        ...draft.channelConfig,
                        shippingProfileId: e.target.value || null,
                      },
                    })
                  }
                  className={cn(
                    "bg-background h-9 w-full rounded-md border px-2.5 text-xs",
                    highlightedAnchor === "field-shipping-profile" && "ring-2 ring-red-400",
                  )}
                >
                  <option value="">请选择运费方案</option>
                  {(metadata?.shippingProfiles ?? []).map((sp) => (
                    <option key={sp.id} value={sp.id}>
                      {sp.name}
                    </option>
                  ))}
                </select>
              </div>

              {(metadata?.categories ?? []).length > 0 && (
                <div className="space-y-1.5 sm:col-span-2">
                  <div className="text-xs font-medium">商品类目</div>
                  <div className="flex flex-wrap gap-1.5">
                    {metadata?.categories.map((cat) => {
                      const active = draft.channelConfig.categoryIds.includes(cat.id)
                      return (
                        <button
                          key={cat.id}
                          type="button"
                          onClick={() => {
                            const nextIds = active
                              ? draft.channelConfig.categoryIds.filter((i) => i !== cat.id)
                              : [...draft.channelConfig.categoryIds, cat.id]
                            setDraft({
                              ...draft,
                              channelConfig: { ...draft.channelConfig, categoryIds: nextIds },
                            })
                          }}
                          className={cn(
                            "rounded-full border px-2.5 py-1 text-xs font-medium transition-colors",
                            active
                              ? "border-primary bg-primary/10 text-primary"
                              : "bg-background text-muted-foreground hover:text-foreground",
                          )}
                        >
                          {cat.name}
                        </button>
                      )
                    })}
                  </div>
                </div>
              )}
            </div>

            {/* 可折叠高级设置 */}
            <div className="border-t pt-3">
              <button
                type="button"
                onClick={() => setAdvancedOpen((v) => !v)}
                className="text-muted-foreground hover:text-foreground inline-flex items-center gap-1 text-xs font-medium"
              >
                {advancedOpen ? (
                  <ChevronUpIcon className="size-3.5" />
                ) : (
                  <ChevronDownIcon className="size-3.5" />
                )}
                高级设置
              </button>

              {advancedOpen && (
                <div className="mt-3 grid gap-3 sm:grid-cols-3">
                  <div className="flex items-center gap-2 text-xs sm:col-span-3">
                    <Checkbox
                      id="field-discountable"
                      checked={draft.channelConfig.discountable}
                      onCheckedChange={(val) =>
                        setDraft({
                          ...draft,
                          channelConfig: { ...draft.channelConfig, discountable: val === true },
                        })
                      }
                    />
                    <label htmlFor="field-discountable" className="cursor-pointer">
                      允许参与折扣
                    </label>
                  </div>
                  <div className="space-y-1">
                    <label htmlFor="field-weight" className="text-xs font-medium">
                      重量 (g)
                    </label>
                    <Input
                      id="field-weight"
                      type="number"
                      value={draft.channelConfig.weight ?? ""}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          channelConfig: {
                            ...draft.channelConfig,
                            weight: e.target.value ? Number(e.target.value) : null,
                          },
                        })
                      }
                      className="h-8 text-xs"
                    />
                  </div>
                  <div className="space-y-1">
                    <label htmlFor="field-origin" className="text-xs font-medium">
                      原产国 (ISO-2)
                    </label>
                    <Input
                      id="field-origin"
                      value={draft.channelConfig.originCountry ?? ""}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          channelConfig: {
                            ...draft.channelConfig,
                            originCountry: e.target.value || null,
                          },
                        })
                      }
                      placeholder="CN"
                      className="h-8 text-xs"
                    />
                  </div>
                  <div className="space-y-1">
                    <label htmlFor="field-hs" className="text-xs font-medium">
                      海关编码
                    </label>
                    <Input
                      id="field-hs"
                      value={draft.channelConfig.hsCode ?? ""}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          channelConfig: { ...draft.channelConfig, hsCode: e.target.value || null },
                        })
                      }
                      className="h-8 text-xs"
                    />
                  </div>
                  <div className="space-y-1 sm:col-span-3">
                    <label htmlFor="field-material" className="text-xs font-medium">
                      材质
                    </label>
                    <Input
                      id="field-material"
                      value={draft.channelConfig.material ?? ""}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          channelConfig: {
                            ...draft.channelConfig,
                            material: e.target.value || null,
                          },
                        })
                      }
                      className="h-8 text-xs"
                    />
                  </div>
                </div>
              )}
            </div>
          </section>
        </div>

        {/* 右栏 3 Tab */}
        <aside className="xl:sticky xl:top-20 xl:self-start">
          <div className="bg-card overflow-hidden rounded-xl border">
            <div className="bg-muted/40 grid grid-cols-3 border-b text-xs font-semibold">
              <button
                type="button"
                onClick={() => setRightTab("preview")}
                className={cn(
                  "py-2.5 transition-colors",
                  rightTab === "preview"
                    ? "bg-card text-primary border-b-primary border-b-2"
                    : "text-muted-foreground hover:text-foreground",
                )}
              >
                预览
              </button>
              <button
                type="button"
                onClick={() => setRightTab("issues")}
                className={cn(
                  "py-2.5 transition-colors",
                  rightTab === "issues"
                    ? "bg-card text-primary border-b-primary border-b-2"
                    : "text-muted-foreground hover:text-foreground",
                )}
              >
                待处理 ({allIssues.length})
              </button>
              <button
                type="button"
                onClick={() => setRightTab("logs")}
                className={cn(
                  "py-2.5 transition-colors",
                  rightTab === "logs"
                    ? "bg-card text-primary border-b-primary border-b-2"
                    : "text-muted-foreground hover:text-foreground",
                )}
              >
                记录 ({logs.length})
              </button>
            </div>

            <div className="p-4">
              {rightTab === "preview" && (
                <SpuPublishPreview
                  title={draft.title}
                  subtitle={draft.subtitle ?? ""}
                  description={draft.description}
                  imageUrls={draft.imageUrls}
                  thumbnailUrl={draft.thumbnailUrl ?? null}
                  options={draft.options}
                  variants={draft.variants}
                  currencies={currencies}
                  sellableStockBySku={sellableStockBySku}
                />
              )}

              {rightTab === "issues" && (
                <div className="space-y-2">
                  {allIssues.length === 0 ? (
                    <div className="text-muted-foreground py-8 text-center text-xs">
                      所有校验已通过，可以发布
                    </div>
                  ) : (
                    allIssues.map((issue) => (
                      <div
                        key={`${issue.code}|${issue.fieldPath}|${issue.targetCode ?? ""}`}
                        className={cn(
                          "flex items-start justify-between gap-2 rounded-lg border p-2.5 text-xs",
                          issue.severity === "ERROR"
                            ? "border-red-200 bg-red-50/50"
                            : "border-amber-200 bg-amber-50/50",
                        )}
                      >
                        <div className="flex min-w-0 items-start gap-2">
                          {issue.severity === "ERROR" ? (
                            <AlertCircleIcon className="mt-0.5 size-3.5 shrink-0 text-red-600" />
                          ) : (
                            <AlertTriangleIcon className="mt-0.5 size-3.5 shrink-0 text-amber-600" />
                          )}
                          <div className="min-w-0">
                            <div className="font-semibold">{issue.title}</div>
                            <div className="text-muted-foreground mt-0.5 text-[11px]">
                              {issue.message}
                            </div>
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => focusIssue(issue)}
                          className="text-primary shrink-0 text-[11px] font-medium hover:underline"
                        >
                          去修改
                        </button>
                      </div>
                    ))
                  )}
                </div>
              )}

              {rightTab === "logs" && (
                <SpuPublishLogsPanel
                  logs={logs}
                  loading={logsLoading}
                  retryingRequestId={retryingRequestId}
                  onRetry={handleRetry}
                />
              )}
            </div>
          </div>
        </aside>
      </div>
      <AssetUploadPicker
        open={assetPickerOpen}
        onOpenChange={setAssetPickerOpen}
        assetType="IMAGE"
        bizScope="GOODS"
        multiple
        onSelect={(urls) => {
          if (!draft) return
          const merged = [...draft.imageUrls, ...urls.filter((u) => !draft.imageUrls.includes(u))]
          setDraft({
            ...draft,
            thumbnailUrl: draft.thumbnailUrl || merged[0] || null,
            imageUrls: merged,
          })
        }}
      />
    </div>
  )
}

function OptionDimensionCard({
  option,
  suggestions,
  onRename,
  onAddValue,
  onRemoveValue,
  onRemove,
}: {
  option: PublishOptionDto
  suggestions: string[]
  onRename: (newTitle: string) => boolean
  onAddValue: (raw: string) => void
  onRemoveValue: (value: string) => void
  onRemove: () => void
}) {
  const [titleInput, setTitleInput] = useState(option.title)
  const [valueInput, setValueInput] = useState("")

  useEffect(() => {
    setTitleInput(option.title)
  }, [option.title])

  function commitRename() {
    const trimmed = titleInput.trim()
    if (!trimmed) {
      setTitleInput(option.title)
      return
    }
    if (trimmed === option.title) return
    const ok = onRename(trimmed)
    if (!ok) {
      setTitleInput(option.title)
    }
  }

  function submitValues() {
    if (!valueInput.trim()) return
    onAddValue(valueInput)
    setValueInput("")
  }

  return (
    <div className="bg-background space-y-2 rounded-lg border p-3">
      <div className="flex items-center gap-2">
        <Input
          aria-label={`属性名 ${option.title}`}
          value={titleInput}
          onChange={(e) => setTitleInput(e.target.value)}
          onBlur={commitRename}
          onKeyDown={(e) => {
            if (e.key === "Enter") {
              e.preventDefault()
              commitRename()
            }
          }}
          className="h-7 max-w-44 text-xs font-semibold"
        />
        <span className="text-muted-foreground text-[11px]">{option.values.length} 个值</span>
        <button
          type="button"
          aria-label={`删除属性 ${option.title}`}
          onClick={onRemove}
          className="text-muted-foreground ml-auto rounded p-1 hover:bg-red-50 hover:text-red-600"
          title="删除属性维度"
        >
          <Trash2Icon className="size-3.5" />
        </button>
      </div>

      <div className="flex flex-wrap items-center gap-1.5">
        {option.values.map((val) => (
          <span
            key={val}
            className="bg-muted inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[11px] font-medium"
          >
            {val}
            <button
              type="button"
              aria-label={`移除属性值 ${option.title} ${val}`}
              onClick={() => onRemoveValue(val)}
              className="text-muted-foreground hover:text-foreground rounded-full"
            >
              <XIcon className="size-3" />
            </button>
          </span>
        ))}
        <div className="flex items-center gap-1">
          <Input
            aria-label={`为 ${option.title} 添加属性值`}
            value={valueInput}
            onChange={(e) => setValueInput(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter") {
                e.preventDefault()
                submitValues()
              }
            }}
            placeholder="添加值，逗号分隔"
            className="h-6 w-32 px-2 text-[11px]"
          />
          <Button
            type="button"
            size="sm"
            variant="ghost"
            className="h-6 px-2 text-[11px]"
            disabled={!valueInput.trim()}
            onClick={submitValues}
          >
            添加
          </Button>
        </div>
      </div>

      {suggestions.length > 0 && (
        <div className="flex flex-wrap items-center gap-1 pt-0.5">
          <span className="text-muted-foreground text-[10px]">可选建议：</span>
          {suggestions.map((val) => (
            <button
              key={val}
              type="button"
              onClick={() => onAddValue(val)}
              className="text-muted-foreground hover:border-primary hover:text-primary rounded-full border border-dashed px-2 py-0.5 text-[10px]"
            >
              + {val}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

const CUSTOM_OPTION_SENTINEL = "__CUSTOM__"

function VariantOptionValueCell({
  skuCode,
  optionTitle,
  optionValues,
  currentValue,
  onChange,
}: {
  skuCode: string
  optionTitle: string
  optionValues: string[]
  currentValue: string
  onChange: (value: string) => void
}) {
  const [customMode, setCustomMode] = useState(false)
  const [customInput, setCustomInput] = useState(currentValue)

  useEffect(() => {
    if (!customMode) {
      setCustomInput(currentValue)
    }
  }, [currentValue, customMode])

  if (optionValues.length > 0 && !customMode) {
    return (
      <select
        aria-label={`${skuCode} ${optionTitle}`}
        value={currentValue}
        onChange={(e) => {
          const val = e.target.value
          if (val === CUSTOM_OPTION_SENTINEL) {
            setCustomInput("")
            setCustomMode(true)
          } else {
            onChange(val)
          }
        }}
        className="bg-background h-7 w-full rounded-md border px-1.5 text-xs"
      >
        <option value="">请选择</option>
        {optionValues.map((val) => (
          <option key={val} value={val}>
            {val}
          </option>
        ))}
        <option value={CUSTOM_OPTION_SENTINEL}>+ 自定义值…</option>
      </select>
    )
  }

  return (
    <Input
      aria-label={`${skuCode} ${optionTitle}`}
      value={customInput}
      autoFocus={customMode}
      placeholder="输入属性值"
      onChange={(e) => setCustomInput(e.target.value)}
      onBlur={() => {
        onChange(customInput.trim())
        if (optionValues.length > 0) setCustomMode(false)
      }}
      onKeyDown={(e) => {
        if (e.key === "Enter") {
          e.preventDefault()
          onChange(customInput.trim())
          if (optionValues.length > 0) setCustomMode(false)
        } else if (e.key === "Escape" && optionValues.length > 0) {
          setCustomInput(currentValue)
          setCustomMode(false)
        }
      }}
      className="h-7 text-xs"
    />
  )
}
