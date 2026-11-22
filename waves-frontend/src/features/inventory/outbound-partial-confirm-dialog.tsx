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
import { confirmPartialOutboundOrder } from "@/lib/api/inventory"
import type { OutboundOrderResponse } from "@/lib/schemas/inventory"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function OutboundPartialConfirmDialog({
  open,
  onOpenChange,
  order,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  order: OutboundOrderResponse
}) {
  const queryClient = useQueryClient()
  const pendingItems = order.items.filter((it) => it.quantity - it.confirmedQuantity > 0)
  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    const init: Record<string, number> = {}
    for (const it of order.items) {
      const remaining = it.quantity - it.confirmedQuantity
      if (remaining > 0) init[it.skuCode] = remaining
    }
    setQuantities(init)
    setError(null)
  }, [open, order])

  const selectedItems = pendingItems
    .map((it) => ({
      skuCode: it.skuCode,
      qty: quantities[it.skuCode] ?? 0,
      remaining: it.quantity - it.confirmedQuantity,
    }))
    .filter((it) => it.qty > 0)

  const hasOverLimit = selectedItems.some((it) => it.qty > it.remaining)
  const valid = selectedItems.length > 0 && !hasOverLimit

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await confirmPartialOutboundOrder(order.outboundOrderCode, {
        items: selectedItems.map((it) => ({ skuCode: it.skuCode, quantity: it.qty })),
      })
      toast.success("已部分确认出库")
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-transaction"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-xl">
        <DialogHeader>
          <DialogTitle>部分确认出库 · {order.outboundOrderCode}</DialogTitle>
          <DialogDescription>
            填写各 SKU 本批出库数量（置 0 表示本批不确认）；全部明细累计确认完毕后单据自动转为
            CONFIRMED。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="rounded-md border">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>SKU</TableHead>
                  <TableHead className="text-right">需求</TableHead>
                  <TableHead className="text-right">已确认</TableHead>
                  <TableHead className="text-right">待确认</TableHead>
                  <TableHead className="w-28 text-right">本次确认</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {pendingItems.map((it) => {
                  const remaining = it.quantity - it.confirmedQuantity
                  const current = quantities[it.skuCode] ?? 0
                  const invalid = current < 0 || current > remaining
                  return (
                    <TableRow key={it.skuCode}>
                      <TableCell className="font-mono text-xs">{it.skuCode}</TableCell>
                      <TableCell className="text-right font-mono">{it.quantity}</TableCell>
                      <TableCell className="text-right font-mono">{it.confirmedQuantity}</TableCell>
                      <TableCell className="text-right font-mono">{remaining}</TableCell>
                      <TableCell className="p-1.5">
                        <input
                          type="number"
                          min={0}
                          max={remaining}
                          value={current}
                          onChange={(e) => {
                            const n = Number(e.target.value)
                            setQuantities((prev) => ({
                              ...prev,
                              [it.skuCode]: Number.isNaN(n) ? 0 : n,
                            }))
                          }}
                          className={`bg-background h-8 w-full rounded-md border px-2 text-right font-mono text-sm ${
                            invalid ? "border-destructive" : "border-input"
                          }`}
                        />
                      </TableCell>
                    </TableRow>
                  )
                })}
                {pendingItems.length === 0 && (
                  <TableRow>
                    <TableCell
                      colSpan={5}
                      className="text-muted-foreground p-6 text-center text-sm"
                    >
                      当前无可部分确认的明细
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </div>

          {hasOverLimit && (
            <p className="text-destructive text-xs">存在超出待确认余量的明细，请修正后再提交。</p>
          )}
          {error && <p className="text-destructive text-sm">{error}</p>}

          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "确认中…" : "确认本批出库"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
