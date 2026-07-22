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

interface FulfillmentItem {
  skuCode: string
  quantity: number
}

interface PackageItemDelivered {
  skuCode: string
  quantity: number
}

interface PackageCreateDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  fulfillmentOrderCode: string
  fulfillmentItems: FulfillmentItem[]
  alreadyPackaged: PackageItemDelivered[]
  onSubmit: (values: {
    packageCode: string
    fulfillmentOrderCode: string
    items: { skuCode: string; quantity: number }[]
  }) => Promise<void>
}

export function PackageCreateDialog({
  open,
  onOpenChange,
  fulfillmentOrderCode,
  fulfillmentItems,
  alreadyPackaged,
  onSubmit,
}: PackageCreateDialogProps) {
  const [code, setCode] = useState("")
  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  const remainingBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const it of fulfillmentItems) map[it.skuCode] = it.quantity
    for (const it of alreadyPackaged) {
      map[it.skuCode] = Math.max(0, (map[it.skuCode] ?? 0) - it.quantity)
    }
    return map
  }, [fulfillmentItems, alreadyPackaged])

  useEffect(() => {
    if (open) {
      setCode("")
      setQuantities(Object.fromEntries(Object.entries(remainingBySku)))
      setSubmitError(null)
    }
  }, [open, remainingBySku])

  const items = useMemo(() => {
    const result: { skuCode: string; quantity: number }[] = []
    for (const it of fulfillmentItems) {
      const qty = quantities[it.skuCode]
      if (qty && qty > 0) result.push({ skuCode: it.skuCode, quantity: qty })
    }
    return result
  }, [fulfillmentItems, quantities])

  const valid = code.trim() && items.length > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      await onSubmit({
        packageCode: code.trim(),
        fulfillmentOrderCode,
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
          <DialogTitle>创建包裹</DialogTitle>
          <DialogDescription>
            将履约明细装箱。全部包裹打包后履约单自动变为 PACKED；全部交接后自动 SHIPPED。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <Field id="packageCode" label="包裹编码" required value={code} onChange={setCode} />

          <div className="space-y-1.5">
            <span className="text-sm font-medium">包裹明细</span>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>SKU</TableHead>
                  <TableHead className="text-right">履约数</TableHead>
                  <TableHead className="text-right">剩余未装</TableHead>
                  <TableHead className="text-right">本次装入</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {fulfillmentItems.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={4} className="text-muted-foreground py-4 text-center">
                      无明细
                    </TableCell>
                  </TableRow>
                )}
                {fulfillmentItems.map((it) => {
                  const remaining = remainingBySku[it.skuCode] ?? 0
                  return (
                    <TableRow key={it.skuCode}>
                      <TableCell className="font-mono">{it.skuCode}</TableCell>
                      <TableCell className="text-right">{it.quantity}</TableCell>
                      <TableCell className="text-right">{remaining}</TableCell>
                      <TableCell className="text-right">
                        <input
                          type="number"
                          min={0}
                          max={remaining}
                          value={quantities[it.skuCode] ?? 0}
                          onChange={(e) =>
                            setQuantities((prev) => ({
                              ...prev,
                              [it.skuCode]: Math.max(0, Number(e.target.value) || 0),
                            }))
                          }
                          className="w-20 rounded-md border px-2 py-1 text-right text-sm"
                        />
                      </TableCell>
                    </TableRow>
                  )
                })}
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
              {submitting ? "创建中…" : "创建包裹"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
