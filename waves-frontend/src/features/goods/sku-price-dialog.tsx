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
import { ApiError } from "@/lib/api/client"
import { updateSkuPrice } from "@/lib/api/goods"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function SkuPriceDialog({
  open,
  onOpenChange,
  sku,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  sku: { id: number; skuCode: string; name: string; price: number | string } | null
}) {
  const queryClient = useQueryClient()
  const [price, setPrice] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open || !sku) return
    setPrice(String(sku.price))
    setError(null)
  }, [open, sku])

  const parsedPrice = Number(price)
  const valid = price.trim() !== "" && Number.isFinite(parsedPrice) && parsedPrice >= 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!sku || !valid) return
    setSubmitting(true)
    setError(null)
    try {
      await updateSkuPrice(sku.id, parsedPrice)
      toast.success(`SKU ${sku.skuCode} 价格已更新`)
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["sku"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-sm">
        <DialogHeader>
          <DialogTitle>SKU 调价</DialogTitle>
          <DialogDescription>
            {sku ? (
              <>
                <span className="font-mono">{sku.skuCode}</span> · {sku.name}（当前{" "}
                <span className="font-mono">{formatMoney(sku.price)}</span>）
              </>
            ) : null}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <Field
            id="sku-new-price"
            label="新价格"
            type="number"
            required
            min={0}
            step="0.01"
            value={price}
            onChange={setPrice}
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
              {submitting ? "保存中…" : "确认调价"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
