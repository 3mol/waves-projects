import { PermissionGate } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { Checkbox } from "@/components/ui/checkbox"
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
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import {
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
} from "@/features/common/b2"
import {
  applyFormulaPricing,
  formatSupplierBadge,
  toNumeric,
  validateDraftBeforeImport,
} from "@/features/goods/sourcing/sourcing-utils"
import { useAttributeDefOptions, useCategoryOptions } from "@/lib/queries/use-goods"
import {
  useIgnoreSourcingDraft,
  useImportSourcingDraft,
  useRetrySourcingDraftMedia,
  useSourcingDraftDetail,
  useUpdateSourcingDraft,
} from "@/lib/queries/use-sourcing"
import {
  SourcingDraftStatusLabels,
  type SourcingImportResponse,
  type SourcingSkuDraftDto,
  type SpecMappingDto,
  type SpecMappingMode,
} from "@/lib/schemas/sourcing"
import { formatDateTime } from "@/lib/utils"
import { Link, useNavigate } from "@tanstack/react-router"
import {
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  Code2,
  ExternalLink,
  ImagePlus,
  Images,
  RefreshCw,
  Star,
  Trash2,
} from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

export function SourcingDraftWorkbench({ draftCode }: { draftCode: string }) {
  const navigate = useNavigate()
  const { data: draft, isLoading, error } = useSourcingDraftDetail(draftCode)
  const { data: categories } = useCategoryOptions()
  const { data: attributeDefs } = useAttributeDefOptions()

  const updateDraft = useUpdateSourcingDraft()
  const retryMedia = useRetrySourcingDraftMedia()
  const importDraft = useImportSourcingDraft()
  const ignoreDraft = useIgnoreSourcingDraft()

  const [title, setTitle] = useState("")
  const [description, setDescription] = useState("")
  const [brand, setBrand] = useState("")
  const [targetCategoryCode, setTargetCategoryCode] = useState("")
  const [targetSpuCode, setTargetSpuCode] = useState("")
  const [imageUrls, setImageUrls] = useState<string[]>([])
  const [specMappings, setSpecMappings] = useState<SpecMappingDto[]>([])
  const [skuDrafts, setSkuDrafts] = useState<SourcingSkuDraftDto[]>([])

  const [multiplier, setMultiplier] = useState("1.8")
  const [markup, setMarkup] = useState("5")
  const [rawOpen, setRawOpen] = useState(false)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [importResult, setImportResult] = useState<SourcingImportResponse | null>(null)

  useEffect(() => {
    if (!draft) return
    setTitle(draft.title)
    setDescription(draft.description)
    setBrand(draft.brand)
    setTargetCategoryCode(draft.targetCategoryCode)
    setTargetSpuCode(draft.targetSpuCode)
    setImageUrls(draft.imageUrls)
    setSpecMappings(draft.specMappings)
    setSkuDrafts(draft.skuDrafts)
  }, [draft])

  const isReadOnly = draft?.draftStatus !== "DRAFT"
  const validationIssues = useMemo(
    () =>
      validateDraftBeforeImport({
        targetCategoryCode,
        targetSpuCode,
        title,
        brand,
        specMappings,
        skuDrafts,
      }),
    [targetCategoryCode, targetSpuCode, title, brand, specMappings, skuDrafts],
  )

  const selectedSkuCount = skuDrafts.filter((s) => s.selected).length
  const autoCreateAttrCount = specMappings.filter((m) => m.mode === "AUTO_CREATE").length
  const failedMediaCount = (draft?.mediaAssets ?? []).filter((a) => a.status === "FAILED").length

  const formattedRawJson = useMemo(() => {
    if (!draft) return ""
    try {
      return JSON.stringify(JSON.parse(draft.rawPayloadJson), null, 2)
    } catch {
      return draft.rawPayloadJson
    }
  }, [draft])

  if (isLoading) {
    return (
      <div className="space-y-5">
        <B2Breadcrumb backTo="/goods/sourcing" domainLabel="货源采集" code={draftCode} />
        <B2DetailSkeleton cards={8} />
      </div>
    )
  }

  if (error || !draft) {
    return (
      <div className="space-y-5">
        <B2Breadcrumb backTo="/goods/sourcing" domainLabel="货源采集" code={draftCode} />
        <B2ErrorCard message={error instanceof Error ? error.message : "未找到采集草稿"} />
      </div>
    )
  }

  const supplierBadgeLabel = formatSupplierBadge(draft.supplier.badge)

  function buildSavePayload() {
    return {
      title: title.trim(),
      description,
      brand: brand.trim(),
      targetCategoryCode: targetCategoryCode.trim(),
      targetSpuCode: targetSpuCode.trim(),
      thumbnailUrl: imageUrls[0] ?? null,
      imageUrls,
      specMappings,
      skuDrafts,
    }
  }

  async function handleSaveDraft(): Promise<boolean> {
    if (isReadOnly) return false
    try {
      await updateDraft.mutateAsync({ draftCode, body: buildSavePayload() })
      toast.success("草稿已暂存（尚未创建正式 SPU / SKU）")
      return true
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "暂存草稿失败")
      return false
    }
  }

  async function handleRetryFailedMedia() {
    try {
      const updated = await retryMedia.mutateAsync({ draftCode })
      const remaining = updated.mediaAssets.filter((a) => a.status === "FAILED").length
      toast.success(
        remaining === 0 ? "全部失败图片已重试归档至素材中心" : `重试完成，仍有 ${remaining} 张失败`,
      )
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "重试失败图片出错")
    }
  }

  async function handleConfirmImport() {
    if (isReadOnly) return
    const saved = await handleSaveDraft()
    if (!saved) return
    try {
      const res = await importDraft.mutateAsync(draftCode)
      setImportResult(res)
      setConfirmOpen(false)
      toast.success(`已创建 SPU ${res.spuCode} 及 ${res.skuCodes.length} 条 SKU`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建 SPU / SKU 失败")
    }
  }

  async function handleToggleIgnore(restore: boolean) {
    try {
      await ignoreDraft.mutateAsync({ draftCode, restore })
      toast.success(restore ? "已恢复为待清洗草稿" : "已忽略该草稿")
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "状态更新失败")
    }
  }

  function handleApplyFormula() {
    const mult = Number.parseFloat(multiplier)
    const add = Number.parseFloat(markup)
    if (!Number.isFinite(mult) || mult < 0 || !Number.isFinite(add)) {
      toast.error("请输入有效的倍数与加价数值")
      return
    }
    setSkuDrafts((prev) => applyFormulaPricing(prev, mult, add, true))
    toast.success(`已按「成本 × ${mult} + ${add}」更新勾选 SKU 售价`)
  }

  function moveImage(index: number, delta: number) {
    const target = index + delta
    if (target < 0 || target >= imageUrls.length) return
    setImageUrls((prev) => {
      const next = [...prev]
      const [item] = next.splice(index, 1)
      if (item !== undefined) next.splice(target, 0, item)
      return next
    })
  }

  function setCoverImage(index: number) {
    if (index === 0) return
    setImageUrls((prev) => {
      const next = [...prev]
      const [item] = next.splice(index, 1)
      if (item !== undefined) next.unshift(item)
      return next
    })
  }

  function addDetailImageToMain(url: string) {
    if (imageUrls.includes(url)) return
    setImageUrls((prev) => [...prev, url])
  }

  const effectiveImportedSpuCode = importResult?.spuCode ?? draft.importedSpuCode

  return (
    <div className="space-y-5 pb-12">
      <B2Breadcrumb backTo="/goods/sourcing" domainLabel="货源采集" code={draft.draftCode} />

      <B2DetailHeader
        code={draft.draftCode}
        badge={<B2Badge status={draft.draftStatus} labels={SourcingDraftStatusLabels} />}
        subtitle={`1688 #${draft.sourceOfferId} · 创建时间 ${formatDateTime(draft.createdAt)} · 修改时间 ${formatDateTime(draft.updatedAt)}`}
        actions={
          <>
            {draft.mediaCollectionName ? (
              <Button size="sm" variant="outline" asChild>
                <Link
                  to="/base/assets"
                  search={{ bizScope: "GOODS", keyword: draft.mediaCollectionName }}
                >
                  <Images className="mr-1.5 size-3.5" />
                  素材中心集合
                </Link>
              </Button>
            ) : null}
            {failedMediaCount > 0 ? (
              <PermissionGate permission="goods:sourcing:write">
                <Button
                  size="sm"
                  variant="outline"
                  disabled={retryMedia.isPending}
                  onClick={handleRetryFailedMedia}
                >
                  <RefreshCw className="mr-1.5 size-3.5" />
                  重试失败图片（{failedMediaCount}）
                </Button>
              </PermissionGate>
            ) : null}
            <Button size="sm" variant="outline" onClick={() => setRawOpen(true)}>
              <Code2 className="mr-1.5 size-3.5" />
              原始 JSON
            </Button>
            {draft.sourceUrl ? (
              <Button size="sm" variant="outline" asChild>
                <a href={draft.sourceUrl} target="_blank" rel="noreferrer">
                  <ExternalLink className="mr-1.5 size-3.5" />
                  1688 原链接
                </a>
              </Button>
            ) : null}
          </>
        }
      />

      {effectiveImportedSpuCode ? (
        <Card className="border-emerald-300 bg-emerald-50/70 dark:border-emerald-900 dark:bg-emerald-950/30">
          <CardContent className="flex flex-wrap items-center gap-3 py-4">
            <CheckCircle2 className="size-5 text-emerald-600" />
            <div className="min-w-0 flex-1 text-sm">
              <div className="font-medium text-emerald-900 dark:text-emerald-200">
                已确认入库为正式商品：
                <span className="ml-1 font-mono font-semibold">{effectiveImportedSpuCode}</span>
              </div>
              <div className="text-muted-foreground mt-0.5 text-xs">
                {draft.importedAt ? `入库时间 ${formatDateTime(draft.importedAt)} · ` : ""}
                已生成 {importResult?.skuCodes.length ?? draft.importedSkuCodes.length} 条 SKU
              </div>
            </div>
            <Button
              size="sm"
              variant="outline"
              onClick={() =>
                navigate({ to: "/goods/spus/$code", params: { code: effectiveImportedSpuCode } })
              }
            >
              查看 SPU 详情
            </Button>
            <Button
              size="sm"
              onClick={() =>
                navigate({
                  to: "/goods/spus/$code/publish",
                  params: { code: effectiveImportedSpuCode },
                })
              }
            >
              前往渠道刊登
            </Button>
          </CardContent>
        </Card>
      ) : (
        <div className="border-b2-accent/30 bg-b2-accent/5 flex items-center gap-2 rounded-lg border px-4 py-2.5 text-xs">
          <AlertTriangle className="text-b2-accent size-4 shrink-0" />
          <span>
            人工确认门禁：当前数据仅位于采集草稿箱，点击「确认创建 SPU & SKU」前
            <strong>不会</strong>
            向正式 SPU / SKU / 商品表写入任何记录。
          </span>
        </div>
      )}

      {/* 货源摘要卡 */}
      <Card>
        <CardHeader className="pb-3">
          <CardTitle className="text-sm font-semibold">1688 货源与供应链参考</CardTitle>
        </CardHeader>
        <CardContent className="grid grid-cols-1 gap-4 text-sm md:grid-cols-4">
          <div className="space-y-1">
            <div className="text-muted-foreground text-xs">供应商</div>
            <div className="font-medium">{draft.supplier.companyName ?? "-"}</div>
            <div className="flex flex-wrap gap-1.5">
              {draft.supplier.isFactory ? <Badge variant="secondary">工厂直供</Badge> : null}
              {supplierBadgeLabel ? <Badge variant="outline">{supplierBadgeLabel}</Badge> : null}
              {draft.supplier.shipsFrom ? (
                <span className="text-muted-foreground text-xs">{draft.supplier.shipsFrom}</span>
              ) : null}
            </div>
          </div>

          <div className="space-y-1">
            <div className="text-muted-foreground text-xs">成本价区间（{draft.currency}）</div>
            <div className="font-mono font-semibold">
              {draft.priceMin ?? "-"}
              {draft.priceMax != null && draft.priceMax !== draft.priceMin
                ? ` ~ ${draft.priceMax}`
                : ""}
            </div>
            <div className="text-muted-foreground text-xs">
              MOQ: {draft.minOrderQuantity ?? "-"} ·{" "}
              {draft.dropshippingSupported ? "支持一件代发" : "批发"}
            </div>
          </div>

          <div className="space-y-1">
            <div className="text-muted-foreground text-xs">单件重量 / 国内运费</div>
            <div className="font-mono">
              {draft.unitWeightKg != null ? `${draft.unitWeightKg} kg` : "-"} / ¥
              {draft.shippingFeeCny ?? "-"}
            </div>
            <div className="text-muted-foreground text-xs">
              定价模式：{draft.priceType ?? "standard"}
            </div>
          </div>

          <div className="space-y-1">
            <div className="text-muted-foreground text-xs">阶梯批发价</div>
            {draft.priceTiers.length === 0 ? (
              <div className="text-muted-foreground text-xs">按变体独立定价（无阶梯价）</div>
            ) : (
              <div className="space-y-0.5 font-mono text-xs">
                {draft.priceTiers.map((t) => (
                  <div key={`${t.minQuantity}-${t.maxQuantity ?? "max"}`}>
                    {t.minQuantity}
                    {t.maxQuantity != null ? `-${t.maxQuantity}` : "+"} 件：¥{t.price}
                  </div>
                ))}
              </div>
            )}
          </div>
        </CardContent>
      </Card>

      {/* SPU 信息编辑 */}
      <Card>
        <CardHeader className="pb-3">
          <CardTitle className="text-sm font-semibold">SPU 基本信息清洗</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="draft-spu-code">
                目标 SPU 编码 <span className="text-destructive">*</span>
              </Label>
              <Input
                id="draft-spu-code"
                value={targetSpuCode}
                onChange={(e) => setTargetSpuCode(e.target.value)}
                disabled={isReadOnly}
                className="font-mono text-sm"
              />
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="draft-category">
                目标商品类目 <span className="text-destructive">*</span>
              </Label>
              <select
                id="draft-category"
                value={targetCategoryCode}
                onChange={(e) => setTargetCategoryCode(e.target.value)}
                disabled={isReadOnly}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                <option value="">请选择 Waves 类目...</option>
                {(categories ?? []).map((cat) => (
                  <option key={cat.code} value={cat.code}>
                    {cat.code} - {cat.name}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <div className="space-y-1.5 md:col-span-2">
              <div className="flex items-center justify-between">
                <Label htmlFor="draft-title">
                  商品标题 <span className="text-destructive">*</span>
                </Label>
                {draft.titleTranslated && !isReadOnly ? (
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    className="h-6 text-xs"
                    onClick={() => setTitle(draft.titleTranslated ?? title)}
                  >
                    使用英文译文
                  </Button>
                ) : null}
              </div>
              <Input
                id="draft-title"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                disabled={isReadOnly}
              />
              {draft.titleTranslated ? (
                <p className="text-muted-foreground text-xs">译文：{draft.titleTranslated}</p>
              ) : null}
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="draft-brand">
                品牌 <span className="text-destructive">*</span>
              </Label>
              <Input
                id="draft-brand"
                value={brand}
                onChange={(e) => setBrand(e.target.value)}
                disabled={isReadOnly}
                placeholder="例如 Waves / 其它"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="draft-desc">商品描述</Label>
            <textarea
              id="draft-desc"
              rows={3}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              disabled={isReadOnly}
              className="border-input bg-background w-full rounded-md border px-3 py-2 text-sm"
            />
          </div>

          {/* 主图集管理 */}
          <div className="space-y-2">
            <Label>
              主图集（首张为封面
              {draft.mediaCollectionName ? `，素材集合标签：${draft.mediaCollectionName}` : ""}）
            </Label>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 md:grid-cols-6">
              {imageUrls.map((url, idx) => (
                <div key={url} className="group relative overflow-hidden rounded-lg border p-1">
                  <img
                    src={url}
                    alt={`主图 ${idx + 1}`}
                    className="bg-muted aspect-square w-full rounded object-cover"
                  />
                  {idx === 0 ? (
                    <Badge className="absolute top-2 left-2 text-[10px]">封面</Badge>
                  ) : null}
                  {!isReadOnly ? (
                    <div className="mt-1 flex items-center justify-between gap-1">
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        className="size-6"
                        title="设为封面"
                        disabled={idx === 0}
                        onClick={() => setCoverImage(idx)}
                      >
                        <Star className="size-3" />
                      </Button>
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        className="size-6"
                        title="前移"
                        disabled={idx === 0}
                        onClick={() => moveImage(idx, -1)}
                      >
                        <ArrowUp className="size-3" />
                      </Button>
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        className="size-6"
                        title="后移"
                        disabled={idx === imageUrls.length - 1}
                        onClick={() => moveImage(idx, 1)}
                      >
                        <ArrowDown className="size-3" />
                      </Button>
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        className="text-destructive size-6"
                        title="删除主图"
                        onClick={() => setImageUrls((prev) => prev.filter((_, i) => i !== idx))}
                      >
                        <Trash2 className="size-3" />
                      </Button>
                    </div>
                  ) : null}
                </div>
              ))}
            </div>

            {draft.detailImageUrls.length > 0 && !isReadOnly ? (
              <details className="rounded-lg border p-2.5">
                <summary className="text-muted-foreground cursor-pointer text-xs font-medium">
                  从详情图挑选补充到主图集（共 {draft.detailImageUrls.length} 张）
                </summary>
                <div className="mt-2 grid grid-cols-3 gap-2 sm:grid-cols-6 md:grid-cols-8">
                  {draft.detailImageUrls.map((url) => {
                    const already = imageUrls.includes(url)
                    return (
                      <button
                        key={url}
                        type="button"
                        disabled={already}
                        onClick={() => addDetailImageToMain(url)}
                        className="relative overflow-hidden rounded border p-0.5 text-left disabled:opacity-40"
                      >
                        <img
                          src={url}
                          alt="详情图候选"
                          className="bg-muted aspect-square w-full rounded object-cover"
                        />
                        {!already ? (
                          <span className="bg-background/85 absolute right-1 bottom-1 rounded p-0.5">
                            <ImagePlus className="size-3" />
                          </span>
                        ) : null}
                      </button>
                    )
                  })}
                </div>
              </details>
            ) : null}
          </div>
        </CardContent>
      </Card>

      {/* 规格属性映射 */}
      {specMappings.length > 0 ? (
        <Card>
          <CardHeader className="pb-3">
            <CardTitle className="text-sm font-semibold">规格属性映射</CardTitle>
          </CardHeader>
          <CardContent className="space-y-3">
            {specMappings.map((mapping, idx) => (
              <div
                key={mapping.sourceAxisName}
                className="grid grid-cols-1 items-center gap-3 rounded-lg border p-3 md:grid-cols-4"
              >
                <div className="text-sm">
                  <div className="font-medium">{mapping.sourceAxisName}</div>
                  {mapping.sourceAxisNameTranslated ? (
                    <div className="text-muted-foreground text-xs">
                      {mapping.sourceAxisNameTranslated}
                    </div>
                  ) : null}
                </div>

                <select
                  className="border-input bg-background h-9 rounded-md border px-3 text-sm"
                  value={mapping.mode}
                  disabled={isReadOnly}
                  onChange={(e) => {
                    const mode = e.target.value as SpecMappingMode
                    setSpecMappings((prev) => prev.map((m, i) => (i === idx ? { ...m, mode } : m)))
                  }}
                >
                  <option value="AUTO_CREATE">自动新建 TEXT 属性</option>
                  <option value="MAP_EXISTING">映射到已有属性</option>
                </select>

                {mapping.mode === "AUTO_CREATE" ? (
                  <Input
                    value={mapping.newAttributeName ?? mapping.sourceAxisName}
                    disabled={isReadOnly}
                    placeholder="新建属性名称"
                    onChange={(e) =>
                      setSpecMappings((prev) =>
                        prev.map((m, i) =>
                          i === idx ? { ...m, newAttributeName: e.target.value } : m,
                        ),
                      )
                    }
                    className="md:col-span-2"
                  />
                ) : (
                  <select
                    className="border-input bg-background h-9 rounded-md border px-3 text-sm md:col-span-2"
                    value={mapping.targetAttributeCode ?? ""}
                    disabled={isReadOnly}
                    onChange={(e) =>
                      setSpecMappings((prev) =>
                        prev.map((m, i) =>
                          i === idx ? { ...m, targetAttributeCode: e.target.value || null } : m,
                        ),
                      )
                    }
                  >
                    <option value="">选择已有 AttributeDef...</option>
                    {(attributeDefs ?? []).map((def) => (
                      <option key={def.code} value={def.code}>
                        {def.code} - {def.name} ({def.valueType})
                      </option>
                    ))}
                  </select>
                )}
              </div>
            ))}
          </CardContent>
        </Card>
      ) : null}

      {/* SKU 矩阵与公式算价 */}
      <Card>
        <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-3 pb-3">
          <CardTitle className="text-sm font-semibold">
            SKU 变体矩阵（已选 {selectedSkuCount} / {skuDrafts.length}）
          </CardTitle>
          {!isReadOnly ? (
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <span className="text-muted-foreground">一键算价：成本 ×</span>
              <Input
                aria-label="算价倍数"
                value={multiplier}
                onChange={(e) => setMultiplier(e.target.value)}
                className="h-8 w-16 font-mono text-xs"
              />
              <span className="text-muted-foreground">+</span>
              <Input
                aria-label="算价加价"
                value={markup}
                onChange={(e) => setMarkup(e.target.value)}
                className="h-8 w-16 font-mono text-xs"
              />
              <Button size="sm" variant="outline" className="h-8" onClick={handleApplyFormula}>
                应用至已选
              </Button>
            </div>
          ) : null}
        </CardHeader>
        <CardContent className="overflow-x-auto">
          <table className="w-full min-w-[780px] border-collapse text-sm">
            <thead>
              <tr className="text-muted-foreground border-b text-left text-xs">
                <th className="w-10 p-2">选</th>
                <th className="w-14 p-2">图</th>
                <th className="p-2">SKU 编码</th>
                <th className="p-2">SKU 名称</th>
                <th className="p-2">规格</th>
                <th className="w-24 p-2">1688 成本</th>
                <th className="w-20 p-2">源库存</th>
                <th className="w-28 p-2">入库售价</th>
              </tr>
            </thead>
            <tbody>
              {skuDrafts.map((sku, idx) => (
                <tr key={sku.sourceSkuId ?? idx} className="border-b last:border-b-0">
                  <td className="p-2">
                    <Checkbox
                      checked={sku.selected}
                      disabled={isReadOnly}
                      onCheckedChange={(v) =>
                        setSkuDrafts((prev) =>
                          prev.map((s, i) => (i === idx ? { ...s, selected: v === true } : s)),
                        )
                      }
                    />
                  </td>
                  <td className="p-2">
                    {sku.imageUrl ? (
                      <img
                        src={sku.imageUrl}
                        alt={sku.name}
                        className="bg-muted size-10 rounded border object-cover"
                      />
                    ) : (
                      <div className="bg-muted text-muted-foreground flex size-10 items-center justify-center rounded border text-[10px]">
                        无图
                      </div>
                    )}
                  </td>
                  <td className="p-2">
                    <Input
                      value={sku.skuCode}
                      disabled={isReadOnly}
                      className="h-8 font-mono text-xs"
                      onChange={(e) =>
                        setSkuDrafts((prev) =>
                          prev.map((s, i) => (i === idx ? { ...s, skuCode: e.target.value } : s)),
                        )
                      }
                    />
                  </td>
                  <td className="p-2">
                    <Input
                      value={sku.name}
                      disabled={isReadOnly}
                      className="h-8 text-xs"
                      onChange={(e) =>
                        setSkuDrafts((prev) =>
                          prev.map((s, i) => (i === idx ? { ...s, name: e.target.value } : s)),
                        )
                      }
                    />
                  </td>
                  <td className="p-2">
                    <div className="flex flex-wrap gap-1">
                      {Object.entries(sku.specs).map(([k, v]) => (
                        <Badge key={k} variant="outline" className="text-[11px] font-normal">
                          {k}: {v}
                        </Badge>
                      ))}
                    </div>
                  </td>
                  <td className="p-2 font-mono text-xs">
                    ¥{toNumeric(sku.costPriceCny).toFixed(2)}
                  </td>
                  <td className="text-muted-foreground p-2 font-mono text-xs">
                    {sku.sourceStock ?? "-"}
                  </td>
                  <td className="p-2">
                    <Input
                      type="number"
                      step="0.01"
                      min="0"
                      value={String(sku.salePrice)}
                      disabled={isReadOnly}
                      className="h-8 font-mono text-xs"
                      onChange={(e) =>
                        setSkuDrafts((prev) =>
                          prev.map((s, i) => (i === idx ? { ...s, salePrice: e.target.value } : s)),
                        )
                      }
                    />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </CardContent>
      </Card>

      {/* 底部校验与人工确认栏（已入库状态顶部已有提示条与跳转入口，不重复渲染空操作栏） */}
      {draft.draftStatus !== "IMPORTED" ? (
        <Card className="sticky bottom-3 shadow-md">
          <CardContent className="flex flex-wrap items-center gap-3 py-3.5">
            {draft.draftStatus === "DRAFT" && validationIssues.length > 0 ? (
              <div className="text-destructive flex-1 text-xs">
                还需补齐：{validationIssues.slice(0, 3).join("；")}
                {validationIssues.length > 3 ? ` 等 ${validationIssues.length} 项` : ""}
              </div>
            ) : (
              <div className="text-muted-foreground flex-1 text-xs">
                {draft.draftStatus === "DRAFT"
                  ? `校验通过：将创建 SPU ${targetSpuCode} 与 ${selectedSkuCount} 条 SKU`
                  : `当前草稿状态：${SourcingDraftStatusLabels[draft.draftStatus]}`}
              </div>
            )}

            {draft.draftStatus === "DRAFT" ? (
              <>
                <PermissionGate permission="goods:sourcing:write">
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={ignoreDraft.isPending}
                    onClick={() => handleToggleIgnore(false)}
                  >
                    忽略草稿
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={updateDraft.isPending}
                    onClick={handleSaveDraft}
                  >
                    {updateDraft.isPending ? "保存中..." : "暂存草稿"}
                  </Button>
                </PermissionGate>
                <PermissionGate
                  permission={["goods:sourcing:write", "goods:spu:write", "goods:sku:write"]}
                  mode="all"
                >
                  <Button
                    size="sm"
                    disabled={validationIssues.length > 0 || importDraft.isPending}
                    onClick={() => setConfirmOpen(true)}
                  >
                    确认创建 SPU & SKU
                  </Button>
                </PermissionGate>
              </>
            ) : null}

            {draft.draftStatus === "IGNORED" ? (
              <PermissionGate permission="goods:sourcing:write">
                <Button
                  variant="outline"
                  size="sm"
                  disabled={ignoreDraft.isPending}
                  onClick={() => handleToggleIgnore(true)}
                >
                  恢复为待清洗草稿
                </Button>
              </PermissionGate>
            ) : null}
          </CardContent>
        </Card>
      ) : null}

      {/* 二次确认弹窗 */}
      <Dialog open={confirmOpen} onOpenChange={setConfirmOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>确认创建正式 SPU & SKU？</DialogTitle>
            <DialogDescription>
              确认后将在单事务内写入正式商品主数据并锁定当前草稿（不会自动创建 Goods 或自动刊登）。
            </DialogDescription>
          </DialogHeader>
          <div className="bg-muted/40 space-y-1.5 rounded-lg border p-3 text-sm">
            <div>
              SPU 编码：<span className="font-mono font-semibold">{targetSpuCode}</span>
            </div>
            <div>目标类目：{targetCategoryCode}</div>
            <div>品牌：{brand}</div>
            <div>主图数量：{imageUrls.length} 张</div>
            <div>将创建 SKU：{selectedSkuCount} 条</div>
            <div>自动新建 TEXT 属性：{autoCreateAttrCount} 个</div>
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setConfirmOpen(false)}>
              取消
            </Button>
            <Button
              disabled={importDraft.isPending || updateDraft.isPending}
              onClick={handleConfirmImport}
            >
              {importDraft.isPending ? "创建中..." : "确认创建"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 原始 JSON 抽屉 */}
      <Sheet open={rawOpen} onOpenChange={setRawOpen}>
        <SheetContent className="w-full overflow-y-auto sm:max-w-2xl">
          <SheetHeader>
            <SheetTitle>原始 1688 采集报文</SheetTitle>
            <SheetDescription>OfferID: {draft.sourceOfferId}</SheetDescription>
          </SheetHeader>
          <pre className="bg-muted mt-4 overflow-x-auto rounded-lg p-3 font-mono text-[11px] leading-relaxed">
            {formattedRawJson}
          </pre>
        </SheetContent>
      </Sheet>
    </div>
  )
}
