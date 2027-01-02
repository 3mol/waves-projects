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
import { DocRef } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import { confirmPurchaseDraftPool } from "@/lib/api/purchase"
import { usePurchaseDraftPoolConfirmPreview } from "@/lib/queries/use-purchase"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { AlertTriangleIcon, ExternalLinkIcon, Loader2Icon, WarehouseIcon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

export function DraftPoolConfirmDialog({
  open,
  onOpenChange,
  draftCode,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  draftCode: string | undefined
}) {
  const queryClient = useQueryClient()
  const [respectMoq, setRespectMoq] = useState(true)
  const [selectedSkus, setSelectedSkus] = useState<Record<string, boolean>>({})
  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [highStockConfirmed, setHighStockConfirmed] = useState(false)
  const [awaitingHighStockConfirm, setAwaitingHighStockConfirm] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [createdPo, setCreatedPo] = useState<PurchaseOrderResponse | null>(null)

  const previewQuery = usePurchaseDraftPoolConfirmPreview(draftCode, respectMoq, open)
  const preview = previewQuery.data

  useEffect(() => {
    if (!open) {
      setHighStockConfirmed(false)
      setAwaitingHighStockConfirm(false)
      setError(null)
      setCreatedPo(null)
    }
  }, [open])

  useEffect(() => {
    if (!preview) return
    setSelectedSkus((prev) => {
      const next: Record<string, boolean> = {}
      for (const item of preview.items) {
        next[item.skuCode] = prev[item.skuCode] ?? true
      }
      return next
    })
    setQuantities((prev) => {
      const next: Record<string, number> = {}
      for (const item of preview.items) {
        next[item.skuCode] = prev[item.skuCode] ?? item.plannedQuantity
      }
      return next
    })
  }, [preview])

  const selectedItems = useMemo(() => {
    if (!preview) return []
    return preview.items.filter((item) => selectedSkus[item.skuCode] !== false)
  }, [preview, selectedSkus])

  const selectedHighStockItems = useMemo(
    () => selectedItems.filter((item) => item.highStockWarning),
    [selectedItems],
  )

  const estimatedTotal = useMemo(() => {
    if (!preview) return 0
    return selectedItems.reduce((sum, item) => {
      const rawQty = quantities[item.skuCode] ?? item.plannedQuantity
      const effQty = respectMoq ? Math.max(rawQty, item.minOrderQuantity) : rawQty
      return sum + Number(item.unitPrice) * effQty
    }, 0)
  }, [preview, selectedItems, quantities, respectMoq])

  function toggleSku(skuCode: string, checked: boolean) {
    setSelectedSkus((prev) => ({ ...prev, [skuCode]: checked }))
    setAwaitingHighStockConfirm(false)
    setHighStockConfirmed(false)
    setError(null)
  }

  function changeQty(skuCode: string, nextQty: number) {
    setQuantities((prev) => ({ ...prev, [skuCode]: Math.max(1, nextQty || 1) }))
  }

  async function doConfirm(forceConfirmHighStock: boolean) {
    if (!draftCode || selectedItems.length === 0) return
    setSubmitting(true)
    setError(null)
    try {
      const res = await confirmPurchaseDraftPool(draftCode, {
        respectMoq,
        confirmHighStock: forceConfirmHighStock,
        items: selectedItems.map((it) => ({
          skuCode: it.skuCode,
          quantity: Math.max(1, quantities[it.skuCode] ?? it.plannedQuantity),
        })),
      })
      if (res.purchaseOrder) {
        setCreatedPo(res.purchaseOrder)
        toast.success(`已创建正式采购单 ${res.purchaseOrder.purchaseOrderCode}`)
      }
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["purchase-draft-pool"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-analysis"] }),
      ])
    } catch (e) {
      if (e instanceof ApiError && e.code === 4026) {
        setAwaitingHighStockConfirm(true)
      }
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setSubmitting(false)
    }
  }

  function handleSubmit() {
    if (selectedHighStockItems.length > 0 && !highStockConfirmed) {
      setAwaitingHighStockConfirm(true)
      return
    }
    void doConfirm(selectedHighStockItems.length > 0 && highStockConfirmed)
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[92vh] max-w-4xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>核查各仓可用库存并转正式采购单 · {draftCode ?? ""}</DialogTitle>
          <DialogDescription>
            {preview
              ? `供应商 ${preview.supplierName}（${preview.supplierCode}）· 币种 ${preview.currencyCode} · 高库存提示阈值：可用库存 > ${preview.stockWarnThreshold}`
              : "正在实时读取各仓库可用库存与最新阶梯价…"}
          </DialogDescription>
        </DialogHeader>

        {createdPo ? (
          <div className="space-y-4">
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-900">
              <div className="font-medium">已从草稿池转正并创建正式采购单：</div>
              <div className="mt-2 flex items-center justify-between">
                <DocRef type="purchase-order" code={createdPo.purchaseOrderCode} />
                <span className="font-mono font-semibold">
                  {createdPo.currencyCode ?? preview?.currencyCode ?? "CNY"}{" "}
                  {formatMoney(createdPo.totalAmount)}
                </span>
              </div>
            </div>
            <DialogFooter>
              <Button type="button" onClick={() => onOpenChange(false)}>
                完成
              </Button>
            </DialogFooter>
          </div>
        ) : previewQuery.isLoading ? (
          <div className="text-muted-foreground flex items-center justify-center gap-2 py-12 text-sm">
            <Loader2Icon className="size-4 animate-spin" />
            正在实时查询各仓库可用库存…
          </div>
        ) : previewQuery.error || !preview ? (
          <div className="space-y-3 py-4">
            <p className="text-destructive text-sm">
              加载库存预览失败：
              {previewQuery.error instanceof Error
                ? previewQuery.error.message
                : String(previewQuery.error ?? "未知错误")}
            </p>
            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
                关闭
              </Button>
            </DialogFooter>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Checkbox
                  id="pool-confirm-respect-moq"
                  checked={respectMoq}
                  onCheckedChange={(checked) => setRespectMoq(Boolean(checked))}
                />
                <Label htmlFor="pool-confirm-respect-moq" className="cursor-pointer text-xs">
                  低于 MOQ 时按最小起订量补足采购数量并重算阶梯价
                </Label>
              </div>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => void previewQuery.refetch()}
                disabled={previewQuery.isFetching}
              >
                {previewQuery.isFetching ? "刷新中…" : "刷新实时库存"}
              </Button>
            </div>

            {selectedHighStockItems.length > 0 && (
              <div className="rounded-lg border border-amber-300 bg-amber-50 p-3 text-xs text-amber-950">
                <div className="flex items-start gap-2">
                  <AlertTriangleIcon className="mt-0.5 size-4 shrink-0 text-amber-600" />
                  <div className="space-y-1.5">
                    <div className="font-semibold">
                      高库存提醒：以下 {selectedHighStockItems.length} 个已选 SKU
                      当前全仓可用库存大于 {preview.stockWarnThreshold}
                    </div>
                    <ul className="list-inside list-disc space-y-0.5 font-mono">
                      {selectedHighStockItems.map((it) => (
                        <li key={it.skuCode}>
                          {it.skuCode}：合计可用 <strong>{it.totalAvailableQty}</strong>
                          {it.totalInTransitQty > 0 ? `（在途 ${it.totalInTransitQty}）` : ""}
                        </li>
                      ))}
                    </ul>
                    <div className="pt-1">
                      您可以取消勾选高库存 SKU 以跳过采购，或勾选下方确认继续创建。
                    </div>
                    {awaitingHighStockConfirm && (
                      <div className="mt-2 flex items-center gap-2 rounded border border-amber-400 bg-white/80 p-2">
                        <Checkbox
                          id="confirm-high-stock-checkbox"
                          checked={highStockConfirmed}
                          onCheckedChange={(checked) => setHighStockConfirmed(Boolean(checked))}
                        />
                        <Label
                          htmlFor="confirm-high-stock-checkbox"
                          className="cursor-pointer font-medium text-amber-950"
                        >
                          已知悉上述 SKU 可用库存大于 {preview.stockWarnThreshold}
                          ，确定仍要创建正式采购单
                        </Label>
                      </div>
                    )}
                  </div>
                </div>
              </div>
            )}

            <div className="space-y-2.5">
              {preview.items.map((item) => {
                const checked = selectedSkus[item.skuCode] !== false
                const qty = quantities[item.skuCode] ?? item.plannedQuantity
                const effQty = respectMoq ? Math.max(qty, item.minOrderQuantity) : qty
                return (
                  <div
                    key={item.skuCode}
                    className={`rounded-lg border p-3 transition-colors ${
                      !checked
                        ? "bg-muted/40 opacity-65"
                        : item.highStockWarning
                          ? "border-amber-300 bg-amber-50/40"
                          : "bg-card"
                    }`}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-3">
                      <div className="flex items-center gap-2.5">
                        <Checkbox
                          checked={checked}
                          onCheckedChange={(val) => toggleSku(item.skuCode, Boolean(val))}
                        />
                        <div>
                          <div className="flex items-center gap-2">
                            <span className="font-mono text-sm font-semibold">{item.skuCode}</span>
                            {item.highStockWarning && (
                              <span className="inline-flex items-center gap-1 rounded bg-amber-100 px-1.5 py-0.5 text-[11px] font-medium text-amber-900">
                                <AlertTriangleIcon className="size-3" />
                                库存高于 {preview.stockWarnThreshold}
                              </span>
                            )}
                            {item.sourceUrl && (
                              <a
                                href={item.sourceUrl}
                                target="_blank"
                                rel="noreferrer"
                                className="text-primary hover:opacity-80"
                                title="打开 1688 货源链接"
                              >
                                <ExternalLinkIcon className="size-3.5" />
                              </a>
                            )}
                          </div>
                          <div className="text-muted-foreground mt-0.5 text-xs">
                            订单汇总需求 {item.demandQuantity} · MOQ {item.minOrderQuantity} · 单价{" "}
                            {preview.currencyCode} {formatMoney(item.unitPrice)}
                            {item.matchedTier ? `（阶梯 ≥${item.matchedTier.minQuantity}）` : ""}
                          </div>
                        </div>
                      </div>

                      <div className="flex items-center gap-3">
                        <div className="text-right">
                          <div className="text-muted-foreground text-[11px]">拟采数量</div>
                          <Input
                            type="number"
                            min={1}
                            disabled={!checked}
                            value={qty}
                            onChange={(e) => changeQty(item.skuCode, Number(e.target.value))}
                            className="h-7 w-20 text-right font-mono text-xs"
                          />
                        </div>
                        <div className="min-w-24 text-right text-xs">
                          <div className="text-muted-foreground text-[11px]">
                            实采{respectMoq && effQty > qty ? "（已补MOQ）" : ""}
                          </div>
                          <div className="font-mono font-semibold">
                            {effQty} 件 · {formatMoney(Number(item.unitPrice) * effQty)}
                          </div>
                        </div>
                      </div>
                    </div>

                    <div className="mt-2.5 border-t pt-2">
                      <div className="text-muted-foreground mb-1.5 flex items-center gap-1.5 text-[11px]">
                        <WarehouseIcon className="size-3" />
                        <span>
                          各仓库当前可用库存（合计可用{" "}
                          <strong
                            className={item.highStockWarning ? "text-amber-700" : "text-foreground"}
                          >
                            {item.totalAvailableQty}
                          </strong>
                          ，合计在途 {item.totalInTransitQty}）：
                        </span>
                      </div>
                      {item.warehouses.length === 0 ? (
                        <div className="text-muted-foreground text-xs">暂无仓库库存记录</div>
                      ) : (
                        <div className="flex flex-wrap gap-1.5">
                          {item.warehouses.map((wh) => (
                            <span
                              key={wh.warehouseCode}
                              className={`inline-flex items-center gap-1 rounded border px-2 py-0.5 text-[11px] ${
                                wh.availableQty > preview.stockWarnThreshold
                                  ? "border-amber-300 bg-amber-100/70 text-amber-950"
                                  : wh.availableQty > 0
                                    ? "border-emerald-200 bg-emerald-50 text-emerald-900"
                                    : "bg-muted/50 text-muted-foreground"
                              }`}
                            >
                              <span>{wh.warehouseName}</span>
                              <span className="font-mono text-[10px] opacity-70">
                                ({wh.warehouseCode})
                              </span>
                              <strong className="font-mono">可用 {wh.availableQty}</strong>
                              {wh.inTransitQty > 0 && (
                                <span className="font-mono text-[10px]">
                                  · 在途 {wh.inTransitQty}
                                </span>
                              )}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>
                  </div>
                )
              })}
            </div>

            {error && <p className="text-destructive text-sm">{error}</p>}

            <DialogFooter className="items-center sm:justify-between">
              <div className="text-xs">
                已选 <strong>{selectedItems.length}</strong> 个 SKU · 预估总额{" "}
                <span className="font-mono font-semibold">
                  {preview.currencyCode} {formatMoney(estimatedTotal)}
                </span>
              </div>
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  variant="outline"
                  onClick={() => onOpenChange(false)}
                  disabled={submitting}
                >
                  取消
                </Button>
                <Button
                  type="button"
                  disabled={
                    submitting ||
                    selectedItems.length === 0 ||
                    (awaitingHighStockConfirm && !highStockConfirmed)
                  }
                  variant={selectedHighStockItems.length > 0 ? "destructive" : "default"}
                  onClick={handleSubmit}
                >
                  {submitting
                    ? "创建中…"
                    : selectedHighStockItems.length > 0 && !highStockConfirmed
                      ? "确认风险并创建正式采购单"
                      : "确认创建正式采购单"}
                </Button>
              </div>
            </DialogFooter>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
