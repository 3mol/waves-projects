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
import {
  addSkusToDraftPool,
  createPurchaseOrdersFromSkus,
  quoteSkuSuppliers,
} from "@/lib/api/purchase"
import type {
  AddSkusToDraftPoolResponse,
  PurchaseOrderResponse,
  SkuQuoteItemResponse,
} from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link } from "@tanstack/react-router"
import { ExternalLinkIcon, Loader2Icon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function OrderToPurchaseDialog({
  open,
  onOpenChange,
  salesOrderCode,
  initialItems,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  salesOrderCode: string
  initialItems: { skuCode: string; quantity: number }[]
}) {
  const queryClient = useQueryClient()
  const [rows, setRows] = useState<{ skuCode: string; quantity: number }[]>([])
  const [quotes, setQuotes] = useState<SkuQuoteItemResponse[]>([])
  const [loadingQuotes, setLoadingQuotes] = useState(false)
  const [respectMoq, setRespectMoq] = useState(true)
  const [submitting, setSubmitting] = useState(false)
  const [createdOrders, setCreatedOrders] = useState<PurchaseOrderResponse[] | null>(null)
  const [poolResult, setPoolResult] = useState<AddSkusToDraftPoolResponse | null>(null)
  const [skippedSkus, setSkippedSkus] = useState<string[]>([])
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    const merged = new Map<string, number>()
    for (const it of initialItems) {
      if (!it.skuCode.trim()) continue
      merged.set(it.skuCode, (merged.get(it.skuCode) ?? 0) + Math.max(1, it.quantity))
    }
    const nextRows = Array.from(merged.entries()).map(([skuCode, quantity]) => ({
      skuCode,
      quantity,
    }))
    setRows(nextRows)
    setCreatedOrders(null)
    setPoolResult(null)
    setSkippedSkus([])
    setError(null)
    if (nextRows.length > 0) {
      void fetchQuotes(nextRows)
    } else {
      setQuotes([])
    }
  }, [open, initialItems])

  async function fetchQuotes(targetRows: { skuCode: string; quantity: number }[]) {
    setLoadingQuotes(true)
    setError(null)
    try {
      const res = await quoteSkuSuppliers(targetRows)
      setQuotes(res.items)
    } catch (e) {
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingQuotes(false)
    }
  }

  function handleQuantityChange(skuCode: string, nextQty: number) {
    const qty = Math.max(1, nextQty || 1)
    const nextRows = rows.map((r) => (r.skuCode === skuCode ? { ...r, quantity: qty } : r))
    setRows(nextRows)
    void fetchQuotes(nextRows)
  }

  async function handleAddToPool() {
    if (rows.length === 0) return
    setSubmitting(true)
    setError(null)
    try {
      const res = await addSkusToDraftPool({
        sourceOrderCode: salesOrderCode,
        items: rows,
      })
      setPoolResult(res)
      setSkippedSkus(res.skippedSkuCodes)
      toast.success(`已处理 ${res.drafts.length} 张采购草稿池临时单`)
      await queryClient.invalidateQueries({ queryKey: ["purchase-draft-pool"] })
    } catch (e) {
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setSubmitting(false)
    }
  }

  async function handleConfirm() {
    if (rows.length === 0) return
    setSubmitting(true)
    setError(null)
    try {
      const res = await createPurchaseOrdersFromSkus({
        sourceOrderCode: salesOrderCode,
        respectMoq,
        items: rows,
      })
      setCreatedOrders(res.orders)
      setSkippedSkus(res.skippedSkuCodes)
      toast.success(`已按默认供应商生成 ${res.orders.length} 张采购单草稿`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-analysis"] }),
      ])
    } catch (e) {
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setSubmitting(false)
    }
  }

  const matchedCount = quotes.filter((q) => q.matched).length

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-3xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>一键生成采购单 · {salesOrderCode}</DialogTitle>
          <DialogDescription>
            自动匹配每个 SKU 的默认供应商与阶梯采购价，按供应商拆分为多张草稿采购单
          </DialogDescription>
        </DialogHeader>

        {poolResult ? (
          <div className="space-y-3">
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-900">
              {poolResult.drafts.length > 0 ? (
                <>
                  已按默认供应商自动合入采购草稿池（请在转正式单前核查各仓可用库存）：
                  <div className="mt-2 space-y-1.5">
                    {poolResult.drafts.map((d) => (
                      <div key={d.draftCode} className="flex items-center justify-between text-xs">
                        <span className="font-mono font-semibold">
                          {d.draftCode}（{d.action === "MERGED" ? "已并入" : "新建"}）
                        </span>
                        <span>
                          {d.supplierName} · {d.affectedSkuCodes.join("、")}
                        </span>
                      </div>
                    ))}
                  </div>
                </>
              ) : (
                <span>未新增或合并草稿池记录（可能已存在相同订单来源记录或未绑定供应商）。</span>
              )}
            </div>
            {poolResult.duplicateSkippedSkuCodes.length > 0 && (
              <div className="rounded-lg border border-sky-200 bg-sky-50 p-3 text-xs text-sky-900">
                以下 SKU 已从本销售单并入过草稿池（防重跳过）：
                {poolResult.duplicateSkippedSkuCodes.join("、")}
              </div>
            )}
            {skippedSkus.length > 0 && (
              <div className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-xs text-amber-900">
                以下 SKU 未绑定启用中的供应商，已跳过：{skippedSkus.join("、")}
              </div>
            )}
            <DialogFooter>
              <Button type="button" variant="outline" asChild>
                <Link to="/purchase/draft-pool" onClick={() => onOpenChange(false)}>
                  前往采购草稿池核查库存
                </Link>
              </Button>
              <Button type="button" onClick={() => onOpenChange(false)}>
                完成
              </Button>
            </DialogFooter>
          </div>
        ) : createdOrders ? (
          <div className="space-y-3">
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-900">
              已成功生成 <strong>{createdOrders.length}</strong> 张采购单草稿：
              <div className="mt-2 space-y-1.5">
                {createdOrders.map((po) => (
                  <div key={po.purchaseOrderCode} className="flex items-center justify-between">
                    <DocRef type="purchase-order" code={po.purchaseOrderCode} />
                    <span className="text-xs">
                      供应商 <span className="font-mono">{po.supplierCode}</span> ·{" "}
                      <span className="font-mono font-semibold">{formatMoney(po.totalAmount)}</span>
                    </span>
                  </div>
                ))}
              </div>
            </div>
            {skippedSkus.length > 0 && (
              <div className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-xs text-amber-900">
                以下 SKU 未绑定启用中的供应商，已跳过：{skippedSkus.join("、")}
              </div>
            )}
            <DialogFooter>
              <Button type="button" onClick={() => onOpenChange(false)}>
                完成
              </Button>
            </DialogFooter>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Checkbox
                  id="auto-po-respect-moq"
                  checked={respectMoq}
                  onCheckedChange={(checked) => setRespectMoq(Boolean(checked))}
                />
                <Label htmlFor="auto-po-respect-moq" className="cursor-pointer text-xs">
                  低于 MOQ 时自动按最小起订量补足采购数量并重算阶梯价
                </Label>
              </div>
              {loadingQuotes && (
                <span className="text-muted-foreground inline-flex items-center gap-1 text-xs">
                  <Loader2Icon className="size-3.5 animate-spin" />
                  计算报价中…
                </span>
              )}
            </div>

            <div className="overflow-x-auto rounded-lg border">
              <table className="w-full text-xs">
                <thead className="bg-muted/50 border-b">
                  <tr>
                    <th className="px-3 py-2 text-left font-semibold">SKU</th>
                    <th className="px-3 py-2 text-left font-semibold">默认供应商</th>
                    <th className="w-24 px-3 py-2 text-right font-semibold">需求量</th>
                    <th className="w-20 px-3 py-2 text-right font-semibold">MOQ</th>
                    <th className="w-28 px-3 py-2 text-right font-semibold">采购单价</th>
                  </tr>
                </thead>
                <tbody className="divide-y">
                  {rows.map((r) => {
                    const q = quotes.find((item) => item.skuCode === r.skuCode)
                    return (
                      <tr key={r.skuCode}>
                        <td className="px-3 py-2 font-mono">{r.skuCode}</td>
                        <td className="px-3 py-2">
                          {q?.matched ? (
                            <div className="flex items-center gap-1.5">
                              <span>{q.supplierName ?? q.supplierCode}</span>
                              {q.sourceUrl && (
                                <a
                                  href={q.sourceUrl}
                                  target="_blank"
                                  rel="noreferrer"
                                  className="text-primary hover:opacity-80"
                                  title="打开 1688 货源链接"
                                >
                                  <ExternalLinkIcon className="size-3" />
                                </a>
                              )}
                            </div>
                          ) : (
                            <span className="text-amber-700">未绑定货源（将跳过）</span>
                          )}
                        </td>
                        <td className="px-3 py-2 text-right">
                          <Input
                            type="number"
                            min={1}
                            value={r.quantity}
                            onChange={(e) =>
                              handleQuantityChange(r.skuCode, Number(e.target.value))
                            }
                            className="ml-auto h-7 w-20 text-right font-mono text-xs"
                          />
                        </td>
                        <td className="px-3 py-2 text-right font-mono">
                          {q?.matched ? (
                            <span className={q.belowMoq ? "text-amber-700" : ""}>
                              {q.minOrderQuantity}
                            </span>
                          ) : (
                            "—"
                          )}
                        </td>
                        <td className="px-3 py-2 text-right font-mono">
                          {q?.matched && q.resolvedUnitPrice != null ? (
                            <div>
                              <span>
                                {q.currencyCode} {formatMoney(q.resolvedUnitPrice)}
                              </span>
                              {q.matchedTier && (
                                <div className="text-muted-foreground text-[10px]">
                                  阶梯价（≥{q.matchedTier.minQuantity}）
                                </div>
                              )}
                            </div>
                          ) : (
                            "—"
                          )}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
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
              <Button
                type="button"
                variant="outline"
                disabled={submitting || loadingQuotes || matchedCount === 0}
                onClick={handleConfirm}
              >
                直接生成正式采购单
              </Button>
              <Button
                type="button"
                disabled={submitting || loadingQuotes || matchedCount === 0}
                onClick={handleAddToPool}
              >
                {submitting ? "处理中…" : `加入采购草稿池（${matchedCount} 个 SKU）`}
              </Button>
            </DialogFooter>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
