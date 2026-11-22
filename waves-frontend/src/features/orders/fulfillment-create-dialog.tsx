import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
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
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ApiError } from "@/lib/api/client"
import { useEffect, useMemo, useState } from "react"

interface SalesOrderItem {
  platformSku: string
  productSku: string
  quantity: number
}

interface FulfillmentCreateDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  salesOrderCode: string
  salesOrderItems: SalesOrderItem[]
  alreadyFulfilledBySku?: Record<string, number>
  warehouseOptions: ComboboxOption[]
  onSubmit: (values: {
    fulfillmentOrderCode: string
    salesOrderCode: string
    warehouseCode: string
    items: { skuCode: string; quantity: number }[]
  }) => Promise<void>
}

function defaultFoCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `FO-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function FulfillmentCreateDialog({
  open,
  onOpenChange,
  salesOrderCode,
  salesOrderItems,
  alreadyFulfilledBySku,
  warehouseOptions,
  onSubmit,
}: FulfillmentCreateDialogProps) {
  const [code, setCode] = useState("")
  const [warehouseCode, setWarehouseCode] = useState("")
  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  const aggregatedItems = useMemo(() => {
    const map = new Map<string, number>()
    for (const it of salesOrderItems) {
      if (!it.productSku) continue
      map.set(it.productSku, (map.get(it.productSku) ?? 0) + it.quantity)
    }
    return [...map.entries()].map(([skuCode, orderedQty]) => ({ skuCode, orderedQty }))
  }, [salesOrderItems])

  const remainingBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const it of aggregatedItems) {
      map[it.skuCode] = Math.max(0, it.orderedQty - (alreadyFulfilledBySku?.[it.skuCode] ?? 0))
    }
    return map
  }, [aggregatedItems, alreadyFulfilledBySku])

  useEffect(() => {
    if (open) {
      setCode(defaultFoCode())
      setWarehouseCode("")
      setQuantities({ ...remainingBySku })
      setSubmitError(null)
    }
  }, [open, remainingBySku])

  const items = useMemo(() => {
    const result: { skuCode: string; quantity: number }[] = []
    for (const it of aggregatedItems) {
      const qty = quantities[it.skuCode]
      if (qty && qty > 0) result.push({ skuCode: it.skuCode, quantity: qty })
    }
    return result
  }, [aggregatedItems, quantities])

  const valid = code.trim() !== "" && warehouseCode !== "" && items.length > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      await onSubmit({
        fulfillmentOrderCode: code.trim(),
        salesOrderCode,
        warehouseCode,
        items,
      })
      onOpenChange(false)
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-2xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>生成履约单</DialogTitle>
          <DialogDescription>
            确认后系统会自动锁定库存并生成出库单（来源销售单：{salesOrderCode}）
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="fulfillmentOrderCode"
              label="履约单编码"
              required
              value={code}
              onChange={setCode}
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">发货仓库 *</span>
              <Combobox
                options={warehouseOptions}
                value={warehouseCode}
                onChange={setWarehouseCode}
                placeholder="选择仓库"
                emptyText="暂无可用仓库（请先在「仓库管理」启用）"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">履约明细</span>
            <div className="overflow-hidden rounded-lg border">
              <Table>
                <TableHeader>
                  <TableRow className="bg-muted/50 hover:bg-muted/50">
                    <TableHead>产品 SKU</TableHead>
                    <TableHead className="text-right">订单数量</TableHead>
                    <TableHead className="text-right">待履约数</TableHead>
                    <TableHead className="w-28 text-right">本次履约</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {aggregatedItems.length === 0 && (
                    <TableRow>
                      <TableCell colSpan={4} className="text-muted-foreground py-4 text-center">
                        无可履约明细（SO 明细的 productSku 为空）
                      </TableCell>
                    </TableRow>
                  )}
                  {aggregatedItems.map((it) => {
                    const remaining = remainingBySku[it.skuCode] ?? 0
                    return (
                      <TableRow key={it.skuCode}>
                        <TableCell className="font-mono text-xs">{it.skuCode}</TableCell>
                        <TableCell className="text-right font-mono">{it.orderedQty}</TableCell>
                        <TableCell className="text-right font-mono">{remaining}</TableCell>
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={0}
                            max={remaining}
                            disabled={remaining === 0}
                            value={quantities[it.skuCode] ?? 0}
                            onChange={(e) =>
                              setQuantities((prev) => ({
                                ...prev,
                                [it.skuCode]: Math.min(
                                  remaining,
                                  Math.max(0, Number(e.target.value) || 0),
                                ),
                              }))
                            }
                            className="h-8 text-right font-mono"
                          />
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </div>
          </div>

          {submitError && (
            <div className="border-destructive/30 bg-destructive/5 text-destructive rounded-lg border px-3 py-2 text-sm">
              {submitError}
            </div>
          )}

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
              {submitting ? "创建中…" : "创建履约单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
