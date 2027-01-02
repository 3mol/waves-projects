import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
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
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { ApiError } from "@/lib/api/client"
import { upsertSkuSupplier } from "@/lib/api/purchase"
import { useSupplierOptions } from "@/lib/queries/use-purchase"
import type { SkuSupplierResponse } from "@/lib/schemas/purchase"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

type TierRow = {
  key: number
  minQuantity: string
  maxQuantity: string
  price: string
}

export function SkuSupplierDialog({
  open,
  onOpenChange,
  skuCode,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  skuCode: string
  initial?: SkuSupplierResponse | null
}) {
  const isEdit = Boolean(initial)
  const queryClient = useQueryClient()
  const { data: suppliers } = useSupplierOptions(open)

  const [supplierCode, setSupplierCode] = useState("")
  const [sourcePlatform, setSourcePlatform] = useState("1688")
  const [sourceUrl, setSourceUrl] = useState("")
  const [sourceOfferId, setSourceOfferId] = useState("")
  const [currencyCode, setCurrencyCode] = useState("CNY")
  const [unitPrice, setUnitPrice] = useState("")
  const [minOrderQuantity, setMinOrderQuantity] = useState("1")
  const [shippingFee, setShippingFee] = useState("")
  const [leadTimeDays, setLeadTimeDays] = useState("")
  const [isDefault, setIsDefault] = useState(false)
  const [remark, setRemark] = useState("")
  const [tiers, setTiers] = useState<TierRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setSupplierCode(initial.supplierCode)
      setSourcePlatform(initial.sourcePlatform || "1688")
      setSourceUrl(initial.sourceUrl)
      setSourceOfferId(initial.sourceOfferId)
      setCurrencyCode(initial.currencyCode || "CNY")
      setUnitPrice(String(initial.unitPrice))
      setMinOrderQuantity(String(initial.minOrderQuantity))
      setShippingFee(initial.shippingFee != null ? String(initial.shippingFee) : "")
      setLeadTimeDays(initial.leadTimeDays != null ? String(initial.leadTimeDays) : "")
      setIsDefault(initial.isDefault)
      setRemark(initial.remark)
      setTiers(
        initial.priceTiers.map((t, idx) => ({
          key: Date.now() + idx,
          minQuantity: String(t.minQuantity),
          maxQuantity: t.maxQuantity != null ? String(t.maxQuantity) : "",
          price: String(t.price),
        })),
      )
    } else {
      setSupplierCode("")
      setSourcePlatform("1688")
      setSourceUrl("")
      setSourceOfferId("")
      setCurrencyCode("CNY")
      setUnitPrice("")
      setMinOrderQuantity("1")
      setShippingFee("")
      setLeadTimeDays("")
      setIsDefault(false)
      setRemark("")
      setTiers([])
    }
  }, [open, initial])

  const supplierOptions: ComboboxOption[] = useMemo(
    () =>
      (suppliers ?? [])
        .filter((s) => s.status === 1 || s.code === initial?.supplierCode)
        .map((s) => ({ value: s.code, label: `${s.name} · ${s.code}` })),
    [suppliers, initial],
  )

  const parsedPrice = Number(unitPrice)
  const parsedMoq = Number(minOrderQuantity)
  const valid =
    supplierCode.trim() !== "" &&
    unitPrice.trim() !== "" &&
    Number.isFinite(parsedPrice) &&
    parsedPrice >= 0 &&
    Number.isInteger(parsedMoq) &&
    parsedMoq >= 1

  function addTier() {
    setTiers((prev) => [
      ...prev,
      { key: Date.now() + prev.length, minQuantity: "10", maxQuantity: "", price: "" },
    ])
  }

  function updateTier(key: number, patch: Partial<TierRow>) {
    setTiers((prev) => prev.map((t) => (t.key === key ? { ...t, ...patch } : t)))
  }

  function removeTier(key: number) {
    setTiers((prev) => prev.filter((t) => t.key !== key))
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const priceTiers = tiers
        .filter((t) => t.minQuantity.trim() !== "" && t.price.trim() !== "")
        .map((t) => ({
          minQuantity: Number(t.minQuantity),
          maxQuantity: t.maxQuantity.trim() ? Number(t.maxQuantity) : null,
          price: Number(t.price),
        }))
      await upsertSkuSupplier({
        skuCode,
        supplierCode: supplierCode.trim(),
        sourcePlatform: sourcePlatform.trim() || "1688",
        sourceOfferId: sourceOfferId.trim(),
        sourceUrl: sourceUrl.trim(),
        currencyCode: currencyCode.trim().toUpperCase() || "CNY",
        unitPrice: parsedPrice,
        priceTiers,
        minOrderQuantity: parsedMoq,
        shippingFee: shippingFee.trim() ? Number(shippingFee) : null,
        leadTimeDays: leadTimeDays.trim() ? Number(leadTimeDays) : null,
        isDefault,
        status: initial?.status ?? 1,
        remark: remark.trim(),
      })
      toast.success(isEdit ? "货源绑定已更新" : "供应商货源已绑定")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["sku-supplier"] })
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
          <DialogTitle>{isEdit ? `编辑货源 · ${skuCode}` : `绑定供应商 · ${skuCode}`}</DialogTitle>
          <DialogDescription>
            维护 1688 货源链接、采购基准价、阶梯价、MOQ 与默认供应商
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">供应商 *</span>
              <Combobox
                options={supplierOptions}
                value={supplierCode}
                onChange={setSupplierCode}
                placeholder="选择供应商"
                emptyText="暂无供应商（请先在采购管理创建）"
                disabled={isEdit}
              />
            </div>
            <Field
              id="ss-platform"
              label="来源平台"
              value={sourcePlatform}
              onChange={setSourcePlatform}
              placeholder="1688"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-3">
            <Field
              id="ss-currency"
              label="币种"
              value={currencyCode}
              onChange={setCurrencyCode}
              placeholder="CNY"
            />
            <Field
              id="ss-price"
              label="基础采购价 *"
              type="number"
              min={0}
              step="0.01"
              value={unitPrice}
              onChange={setUnitPrice}
              required
            />
            <Field
              id="ss-moq"
              label="MOQ（起订量） *"
              type="number"
              min={1}
              step="1"
              value={minOrderQuantity}
              onChange={setMinOrderQuantity}
              required
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ss-offer-id"
              label="Offer ID"
              value={sourceOfferId}
              onChange={setSourceOfferId}
              placeholder="1016049101328"
            />
            <Field
              id="ss-shipping"
              label="参考运费"
              type="number"
              min={0}
              step="0.01"
              value={shippingFee}
              onChange={setShippingFee}
              placeholder="5.00"
            />
          </div>

          <Field
            id="ss-url"
            label="货源链接（1688 商品页）"
            value={sourceUrl}
            onChange={setSourceUrl}
            placeholder="https://detail.1688.com/offer/..."
          />

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ss-lead-time"
              label="交期（天）"
              type="number"
              min={0}
              step="1"
              value={leadTimeDays}
              onChange={setLeadTimeDays}
            />
            <Field id="ss-remark" label="备注" value={remark} onChange={setRemark} />
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">阶梯批发价（可选）</span>
              <Button type="button" variant="outline" size="sm" onClick={addTier}>
                <PlusIcon className="size-3.5" />
                添加阶梯
              </Button>
            </div>
            {tiers.length > 0 && (
              <div className="space-y-2 rounded-lg border p-3">
                {tiers.map((t) => (
                  <div key={t.key} className="grid grid-cols-[1fr_1fr_1fr_auto] items-center gap-2">
                    <Input
                      type="number"
                      min={1}
                      placeholder="起订量"
                      value={t.minQuantity}
                      onChange={(e) => updateTier(t.key, { minQuantity: e.target.value })}
                      className="h-8 font-mono text-xs"
                    />
                    <Input
                      type="number"
                      min={1}
                      placeholder="上限（留空无上限）"
                      value={t.maxQuantity}
                      onChange={(e) => updateTier(t.key, { maxQuantity: e.target.value })}
                      className="h-8 font-mono text-xs"
                    />
                    <Input
                      type="number"
                      min={0}
                      step="0.01"
                      placeholder="阶梯单价"
                      value={t.price}
                      onChange={(e) => updateTier(t.key, { price: e.target.value })}
                      className="h-8 font-mono text-xs"
                    />
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon"
                      className="size-8"
                      onClick={() => removeTier(t.key)}
                    >
                      <Trash2Icon className="size-4" />
                    </Button>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="flex items-center gap-2">
            <Checkbox
              id="ss-default"
              checked={isDefault}
              onCheckedChange={(checked) => setIsDefault(Boolean(checked))}
            />
            <Label htmlFor="ss-default" className="cursor-pointer text-sm">
              设为该 SKU 的默认采购供应商
            </Label>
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
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "保存中…" : "保存绑定"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
