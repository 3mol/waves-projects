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
  warehouseOptions: ComboboxOption[]
  onSubmit: (values: {
    fulfillmentOrderCode: string
    salesOrderCode: string
    warehouseCode: string
    items: { skuCode: string; quantity: number }[]
  }) => Promise<void>
}

export function FulfillmentCreateDialog({
  open,
  onOpenChange,
  salesOrderCode,
  salesOrderItems,
  warehouseOptions,
  onSubmit,
}: FulfillmentCreateDialogProps) {
  const [code, setCode] = useState("")
  const [warehouseCode, setWarehouseCode] = useState("")
  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setCode("")
      setWarehouseCode("")
      setQuantities(Object.fromEntries(salesOrderItems.map((it) => [it.productSku, it.quantity])))
      setSubmitError(null)
    }
  }, [open, salesOrderItems])

  const items = useMemo(() => {
    const seen = new Set<string>()
    const result: { skuCode: string; quantity: number }[] = []
    for (const it of salesOrderItems) {
      const sku = it.productSku
      if (!sku || seen.has(sku)) continue
      seen.add(sku)
      const qty = quantities[sku]
      if (qty && qty > 0) result.push({ skuCode: sku, quantity: qty })
    }
    return result
  }, [salesOrderItems, quantities])

  const valid = code.trim() && warehouseCode && items.length > 0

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
          <div className="grid grid-cols-2 gap-4">
            <Field
              id="fulfillmentOrderCode"
              label="履约单编码"
              required
              value={code}
              onChange={setCode}
            />
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">发货仓库 *</span>
            <Combobox
              options={warehouseOptions}
              value={warehouseCode}
              onChange={setWarehouseCode}
              placeholder="选择仓库"
              emptyText="无仓库（请先创建）"
            />
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">履约明细</span>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>SKU</TableHead>
                  <TableHead className="text-right">订单数量</TableHead>
                  <TableHead className="text-right">本次履约</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {items.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={3} className="text-muted-foreground py-4 text-center">
                      无可履约明细（SO 明细的 productSku 为空）
                    </TableCell>
                  </TableRow>
                )}
                {salesOrderItems.map((it) => (
                  <TableRow key={it.productSku || it.platformSku}>
                    <TableCell className="font-mono">{it.productSku || "—"}</TableCell>
                    <TableCell className="text-right">{it.quantity}</TableCell>
                    <TableCell className="text-right">
                      <input
                        type="number"
                        min={0}
                        max={it.quantity}
                        value={quantities[it.productSku] ?? 0}
                        onChange={(e) =>
                          setQuantities((prev) => ({
                            ...prev,
                            [it.productSku]: Math.max(0, Number(e.target.value) || 0),
                          }))
                        }
                        className="w-20 rounded-md border px-2 py-1 text-right text-sm"
                      />
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>

          {submitError && <p className="text-destructive text-sm">{submitError}</p>}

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
