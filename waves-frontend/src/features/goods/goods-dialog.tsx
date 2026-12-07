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
import { bindGoodsShop, createGoods, linkGoodsSku } from "@/lib/api/goods"
import { useActiveShops } from "@/lib/queries/use-base"
import {
  useAllSkus,
  useAttributeDefOptions,
  useAttributeGroupOptions,
} from "@/lib/queries/use-goods"
import {
  AttributeValueTypeLabels,
  SalesPlatformLabels,
  SalesPlatformSchema,
  type SalesStatus,
  SalesStatusLabels,
  SalesStatusSchema,
} from "@/lib/schemas/common"
import type {
  AttributeDefResponse,
  AttributeGroupResponse,
  ResolvedAttributeResponse,
} from "@/lib/schemas/goods"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

function resolveGroupAndExtraAttributes(
  groupCodes: string[],
  extraCodes: string[],
  groups: AttributeGroupResponse[],
  defs: AttributeDefResponse[],
): ResolvedAttributeResponse[] {
  const groupMap = new Map(groups.map((g) => [g.groupCode, g]))
  const defMap = new Map(defs.map((d) => [d.code, d]))
  const seen = new Set<string>()
  const result: ResolvedAttributeResponse[] = []

  for (const gCode of groupCodes) {
    const group = groupMap.get(gCode)
    if (!group) continue
    for (const item of group.items) {
      if (seen.has(item.attributeCode)) continue
      seen.add(item.attributeCode)
      result.push({
        code: item.attributeCode,
        name: item.attributeName,
        valueType: item.valueType,
        unit: item.unit,
        options: item.options,
        required: item.required,
      })
    }
  }

  for (const aCode of extraCodes) {
    if (seen.has(aCode)) continue
    const def = defMap.get(aCode)
    if (!def) continue
    seen.add(aCode)
    result.push({
      code: def.code,
      name: def.name,
      valueType: def.valueType,
      unit: def.unit,
      options: def.options,
      required: false,
    })
  }

  return result
}

function AttributeFillSection({
  title,
  groupCodes,
  onGroupCodesChange,
  extraCodes,
  onExtraCodesChange,
  resolved,
  values,
  onValueChange,
  groupOptions,
  defOptions,
}: {
  title: string
  groupCodes: string[]
  onGroupCodesChange: (v: string[]) => void
  extraCodes: string[]
  onExtraCodesChange: (v: string[]) => void
  resolved: ResolvedAttributeResponse[]
  values: Record<string, string>
  onValueChange: (code: string, value: string) => void
  groupOptions: ComboboxOption[]
  defOptions: ComboboxOption[]
}) {
  return (
    <div className="space-y-3 rounded-lg border p-3">
      <div className="text-sm font-medium">{title}</div>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="space-y-1.5">
          <span className="text-muted-foreground text-xs">属性组</span>
          <MultiCombobox
            options={groupOptions}
            value={groupCodes}
            onChange={onGroupCodesChange}
            placeholder="选择属性组"
            emptyText="无可用属性组"
          />
        </div>
        <div className="space-y-1.5">
          <span className="text-muted-foreground text-xs">额外属性</span>
          <MultiCombobox
            options={defOptions}
            value={extraCodes}
            onChange={onExtraCodesChange}
            placeholder="选择额外属性"
            emptyText="无可用属性"
          />
        </div>
      </div>

      {resolved.length > 0 && (
        <div className="space-y-2 border-t pt-2">
          {resolved.map((attr) => (
            <div key={attr.code} className="space-y-1">
              <span className="text-xs">
                {attr.name}
                <span className="text-muted-foreground">
                  （{AttributeValueTypeLabels[attr.valueType]}
                  {attr.unit ? ` · ${attr.unit}` : ""}）
                </span>
                {attr.required && <span className="text-destructive ml-0.5">*</span>}
              </span>
              {attr.valueType === "ENUM" && attr.options.length > 0 ? (
                <Combobox
                  options={attr.options.map((o) => ({ value: o, label: o }))}
                  value={values[attr.code] ?? ""}
                  onChange={(v) => onValueChange(attr.code, v)}
                  placeholder="选择枚举值"
                />
              ) : (
                <Field
                  id={`${title}_${attr.code}`}
                  label=""
                  value={values[attr.code] ?? ""}
                  onChange={(v) => onValueChange(attr.code, v)}
                  type={attr.valueType === "NUMBER" ? "number" : "text"}
                />
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

export function GoodsCreateDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const { data: activeShops } = useActiveShops(open)
  const { data: allSkus } = useAllSkus()
  const { data: groups } = useAttributeGroupOptions()
  const { data: defs } = useAttributeDefOptions()

  const [shopCode, setShopCode] = useState("")
  const [platformSku, setPlatformSku] = useState("")
  const [salesId, setSalesId] = useState("")
  const [name, setName] = useState("")
  const [salesPlatform, setSalesPlatform] = useState("")
  const [salesStatus, setSalesStatus] = useState<SalesStatus>("DRAFT")
  const [relatedSkuCode, setRelatedSkuCode] = useState("")

  const [productGroupCodes, setProductGroupCodes] = useState<string[]>([])
  const [productExtraCodes, setProductExtraCodes] = useState<string[]>([])
  const [productAttrValues, setProductAttrValues] = useState<Record<string, string>>({})

  const [platformGroupCodes, setPlatformGroupCodes] = useState<string[]>([])
  const [platformExtraCodes, setPlatformExtraCodes] = useState<string[]>([])
  const [platformAttrValues, setPlatformAttrValues] = useState<Record<string, string>>({})

  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setShopCode("")
    setPlatformSku("")
    setSalesId("")
    setName("")
    setSalesPlatform("")
    setSalesStatus("DRAFT")
    setRelatedSkuCode("")
    setProductGroupCodes([])
    setProductExtraCodes([])
    setProductAttrValues({})
    setPlatformGroupCodes([])
    setPlatformExtraCodes([])
    setPlatformAttrValues({})
    setError(null)
  }, [open])

  const shopByCode = useMemo(
    () => new Map((activeShops ?? []).map((s) => [s.shopCode, s])),
    [activeShops],
  )

  const shopOptions: ComboboxOption[] = useMemo(
    () =>
      (activeShops ?? []).map((s) => ({
        value: s.shopCode,
        label: `${s.shopName}（${SalesPlatformLabels[s.salesPlatform] ?? s.salesPlatform}）`,
      })),
    [activeShops],
  )

  function handleShopChange(nextShopCode: string) {
    setShopCode(nextShopCode)
    const shop = shopByCode.get(nextShopCode)
    setSalesPlatform(shop?.salesPlatform ?? "")
  }

  const platformOptions: ComboboxOption[] = useMemo(
    () =>
      SalesPlatformSchema.options.map((p) => ({
        value: p,
        label: SalesPlatformLabels[p] ?? p,
      })),
    [],
  )

  const statusOptions: ComboboxOption[] = useMemo(
    () =>
      SalesStatusSchema.options.map((s) => ({
        value: s,
        label: SalesStatusLabels[s] ?? s,
      })),
    [],
  )

  const skuOptions: ComboboxOption[] = useMemo(
    () => (allSkus ?? []).map((s) => ({ value: s.skuCode, label: s.name })),
    [allSkus],
  )

  const groupOptions: ComboboxOption[] = useMemo(
    () => (groups ?? []).map((g) => ({ value: g.groupCode, label: g.name })),
    [groups],
  )

  const defOptions: ComboboxOption[] = useMemo(
    () => (defs ?? []).map((d) => ({ value: d.code, label: d.name })),
    [defs],
  )

  const resolvedProductAttrs = useMemo(
    () =>
      resolveGroupAndExtraAttributes(
        productGroupCodes,
        productExtraCodes,
        groups ?? [],
        defs ?? [],
      ),
    [productGroupCodes, productExtraCodes, groups, defs],
  )

  const resolvedPlatformAttrs = useMemo(
    () =>
      resolveGroupAndExtraAttributes(
        platformGroupCodes,
        platformExtraCodes,
        groups ?? [],
        defs ?? [],
      ),
    [platformGroupCodes, platformExtraCodes, groups, defs],
  )

  const valid =
    shopCode.trim() !== "" &&
    platformSku.trim() !== "" &&
    salesId.trim() !== "" &&
    name.trim() !== "" &&
    salesPlatform.trim() !== ""

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await createGoods({
        shopCode: shopCode.trim(),
        platformSku: platformSku.trim(),
        salesId: salesId.trim(),
        name: name.trim(),
        salesPlatform: salesPlatform.trim(),
        salesStatus,
        relatedSkuCode: relatedSkuCode || null,
        productAttributeGroupCodes: productGroupCodes,
        extraProductAttributeCodes: productExtraCodes,
        productAttributes: resolvedProductAttrs.map((a) => ({
          code: a.code,
          value: productAttrValues[a.code] ?? "",
        })),
        platformAttributeGroupCodes: platformGroupCodes,
        extraPlatformAttributeCodes: platformExtraCodes,
        platformAttributes: resolvedPlatformAttrs.map((a) => ({
          code: a.code,
          value: platformAttrValues[a.code] ?? "",
        })),
      })
      toast.success("平台商品已创建")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["goods"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-2xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>新建平台商品</DialogTitle>
          <DialogDescription>
            登记平台在售/草稿 SKU 映射，支持绑定内部产品 SKU 与扩展属性
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">所属店铺 *</span>
              <Combobox
                options={shopOptions}
                value={shopCode}
                onChange={handleShopChange}
                placeholder="选择所属店铺"
                emptyText="暂无活跃店铺，请先在基础数据新增店铺"
              />
            </div>
            <div className="space-y-1.5">
              <span className="text-sm font-medium">销售平台（随店铺锁定）</span>
              <Combobox
                options={platformOptions}
                value={salesPlatform}
                onChange={setSalesPlatform}
                placeholder="选择店铺后自动填充"
                disabled
              />
            </div>
          </div>

          <div className="grid grid-cols-2 gap-4">
            <Field
              id="goods-platform-sku"
              label="平台 SKU"
              required
              value={platformSku}
              onChange={setPlatformSku}
              placeholder="AMZ-RED-XL-001"
            />
            <Field
              id="goods-sales-id"
              label="销售 ID"
              required
              value={salesId}
              onChange={setSalesId}
              placeholder="ASIN / Listing ID"
            />
          </div>

          <div className="grid grid-cols-2 gap-4">
            <Field
              id="goods-name"
              label="商品名称"
              required
              value={name}
              onChange={setName}
              placeholder="平台商品展示名称"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">销售状态</span>
              <Combobox
                options={statusOptions}
                value={salesStatus}
                onChange={(v) => setSalesStatus(v as SalesStatus)}
                placeholder="选择销售状态"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">关联内部 SKU（可选）</span>
              {relatedSkuCode && (
                <button
                  type="button"
                  onClick={() => setRelatedSkuCode("")}
                  className="text-muted-foreground hover:text-foreground text-xs"
                >
                  清除选择
                </button>
              )}
            </div>
            <Combobox
              options={skuOptions}
              value={relatedSkuCode}
              onChange={setRelatedSkuCode}
              placeholder="选择内部产品 SKU"
              emptyText="暂无可选 SKU"
            />
            {salesStatus === "ON_SALE" && !relatedSkuCode && (
              <p className="text-xs text-amber-700">
                提示：建议在售状态先关联内部 SKU，后续履约需要依赖 SKU 映射。
              </p>
            )}
          </div>

          <AttributeFillSection
            title="商品属性（可选）"
            groupCodes={productGroupCodes}
            onGroupCodesChange={setProductGroupCodes}
            extraCodes={productExtraCodes}
            onExtraCodesChange={setProductExtraCodes}
            resolved={resolvedProductAttrs}
            values={productAttrValues}
            onValueChange={(c, v) => setProductAttrValues((prev) => ({ ...prev, [c]: v }))}
            groupOptions={groupOptions}
            defOptions={defOptions}
          />

          <AttributeFillSection
            title="平台属性（可选）"
            groupCodes={platformGroupCodes}
            onGroupCodesChange={setPlatformGroupCodes}
            extraCodes={platformExtraCodes}
            onExtraCodesChange={setPlatformExtraCodes}
            resolved={resolvedPlatformAttrs}
            values={platformAttrValues}
            onValueChange={(c, v) => setPlatformAttrValues((prev) => ({ ...prev, [c]: v }))}
            groupOptions={groupOptions}
            defOptions={defOptions}
          />

          {error && <p className="text-destructive text-sm">{error}</p>}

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
              {submitting ? "提交中…" : "创建商品"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function LinkSkuDialog({
  open,
  onOpenChange,
  goodsId,
  platformSku,
  currentSkuCode,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  goodsId: number
  platformSku: string
  currentSkuCode?: string | null
}) {
  const queryClient = useQueryClient()
  const { data: allSkus } = useAllSkus()
  const [selectedSkuCode, setSelectedSkuCode] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setSelectedSkuCode(currentSkuCode ?? "")
    setError(null)
  }, [open, currentSkuCode])

  const skuOptions: ComboboxOption[] = useMemo(
    () => (allSkus ?? []).map((s) => ({ value: s.skuCode, label: s.name })),
    [allSkus],
  )

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!selectedSkuCode) return
    setSubmitting(true)
    setError(null)
    try {
      await linkGoodsSku(goodsId, selectedSkuCode)
      toast.success("已关联产品 SKU")
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["goods"] }),
        queryClient.invalidateQueries({ queryKey: ["sku"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>{currentSkuCode ? "换绑产品 SKU" : "关联产品 SKU"}</DialogTitle>
          <DialogDescription>
            为平台商品 <span className="font-mono">{platformSku}</span> 绑定内部 SKU
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <span className="text-sm font-medium">选择内部 SKU *</span>
            <Combobox
              options={skuOptions}
              value={selectedSkuCode}
              onChange={setSelectedSkuCode}
              placeholder="搜索并选择 SKU"
              emptyText="暂无可选 SKU"
            />
          </div>

          {error && <p className="text-destructive text-sm">{error}</p>}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button type="submit" disabled={submitting || !selectedSkuCode}>
              {submitting ? "保存中…" : "确认绑定"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function BindShopDialog({
  open,
  onOpenChange,
  goodsId,
  platformSku,
  salesPlatform,
  currentShopCode,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  goodsId: number
  platformSku: string
  salesPlatform: string
  currentShopCode: string
}) {
  const queryClient = useQueryClient()
  const { data: activeShops } = useActiveShops(open)
  const [selectedShopCode, setSelectedShopCode] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setSelectedShopCode(currentShopCode)
    setError(null)
  }, [open, currentShopCode])

  const shopOptions: ComboboxOption[] = useMemo(
    () =>
      (activeShops ?? [])
        .filter((s) => s.salesPlatform === salesPlatform)
        .map((s) => ({
          value: s.shopCode,
          label: `${s.shopName}（${SalesPlatformLabels[s.salesPlatform] ?? s.salesPlatform}）`,
        })),
    [activeShops, salesPlatform],
  )

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!selectedShopCode) return
    setSubmitting(true)
    setError(null)
    try {
      await bindGoodsShop(goodsId, selectedShopCode)
      toast.success("已变更所属店铺")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["goods"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>变更所属店铺</DialogTitle>
          <DialogDescription>
            将平台商品 <span className="font-mono">{platformSku}</span> 改绑至同平台（
            {SalesPlatformLabels[salesPlatform] ?? salesPlatform}）下的其他店铺
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <span className="text-sm font-medium">目标店铺 *</span>
            <Combobox
              options={shopOptions}
              value={selectedShopCode}
              onChange={setSelectedShopCode}
              placeholder="选择目标店铺"
              emptyText="当前平台暂无其他活跃店铺"
            />
          </div>

          {error && <p className="text-destructive text-sm">{error}</p>}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button type="submit" disabled={submitting || !selectedShopCode}>
              {submitting ? "保存中…" : "确认变更"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
