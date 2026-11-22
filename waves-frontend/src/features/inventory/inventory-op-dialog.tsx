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
import { Label } from "@/components/ui/label"
import { ApiError } from "@/lib/api/client"
import { adjustInventory, qualityHold, qualityRelease } from "@/lib/api/inventory"
import { useSkuOptions, useWarehouseOptions } from "@/lib/queries/use-inventory"
import { InventoryQtyTypeLabels, InventoryQtyTypeSchema } from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

export type InventoryOpMode = "quality-hold" | "quality-release" | "adjustment"

type QtyType = z.infer<typeof InventoryQtyTypeSchema>

const MODE_META: Record<
  InventoryOpMode,
  { title: string; description: string; refPrefix: string; qtyLabel: string }
> = {
  "quality-hold": {
    title: "质检冻结",
    description: "将指定仓库 SKU 的可用库存（availableQty）冻结转入不可用库存（unavailableQty）",
    refPrefix: "QH",
    qtyLabel: "冻结数量（正整数）",
  },
  "quality-release": {
    title: "质检释放",
    description: "将不可用库存（unavailableQty）质检合格后释放回可用库存（availableQty）",
    refPrefix: "QR",
    qtyLabel: "释放数量（正整数）",
  },
  adjustment: {
    title: "库存调整",
    description: "直接盘盈/盘亏调整指定库存桶数量（正数增加、负数扣减）",
    refPrefix: "ADJ",
    qtyLabel: "调整量（非零整数，正增负减）",
  },
}

function defaultRefCode(prefix: string): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `${prefix}-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function InventoryOpDialog({
  open,
  onOpenChange,
  mode,
  preset,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  mode: InventoryOpMode
  preset?: { warehouseCode: string; skuCode: string } | null
}) {
  const meta = MODE_META[mode]
  const queryClient = useQueryClient()
  const { data: warehousePage } = useWarehouseOptions(open)
  const { data: skuPage } = useSkuOptions(open)

  const [warehouseCode, setWarehouseCode] = useState("")
  const [skuCode, setSkuCode] = useState("")
  const [qtyType, setQtyType] = useState<QtyType>("AVAILABLE")
  const [quantity, setQuantity] = useState<string>("1")
  const [referenceCode, setReferenceCode] = useState("")
  const [referenceType, setReferenceType] = useState("MANUAL")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setWarehouseCode(preset?.warehouseCode ?? "")
    setSkuCode(preset?.skuCode ?? "")
    setQtyType("AVAILABLE")
    setQuantity("1")
    setReferenceCode(defaultRefCode(meta.refPrefix))
    setReferenceType("MANUAL")
    setError(null)
  }, [open, preset, meta.refPrefix])

  const warehouseOptions: ComboboxOption[] = useMemo(
    () =>
      (warehousePage?.content ?? []).map((w) => ({
        value: w.code,
        label: `${w.name} (${w.code})`,
      })),
    [warehousePage],
  )

  const skuOptions: ComboboxOption[] = useMemo(
    () =>
      (skuPage?.content ?? []).map((s) => ({
        value: s.skuCode,
        label: `${s.name} (${s.skuCode})`,
      })),
    [skuPage],
  )

  const parsedQty = Number(quantity)
  const qtyValid =
    Number.isInteger(parsedQty) && (mode === "adjustment" ? parsedQty !== 0 : parsedQty > 0)
  const valid = warehouseCode !== "" && skuCode !== "" && qtyValid && referenceCode.trim() !== ""

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const common = {
        warehouseCode,
        skuCode,
        quantity: parsedQty,
        referenceCode: referenceCode.trim(),
        referenceType: referenceType.trim() || "MANUAL",
      }
      if (mode === "quality-hold") {
        await qualityHold(common)
      } else if (mode === "quality-release") {
        await qualityRelease(common)
      } else {
        await adjustInventory({ ...common, qtyType })
      }
      toast.success(`${meta.title}成功`)
      onOpenChange(false)
      await Promise.all([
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
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>{meta.title}</DialogTitle>
          <DialogDescription>{meta.description}</DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <Label>
              仓库<span className="text-destructive ml-0.5">*</span>
            </Label>
            <Combobox
              options={warehouseOptions}
              value={warehouseCode}
              onChange={setWarehouseCode}
              disabled={Boolean(preset?.warehouseCode)}
              placeholder="选择仓库"
            />
          </div>

          <div className="space-y-1.5">
            <Label>
              SKU<span className="text-destructive ml-0.5">*</span>
            </Label>
            <Combobox
              options={skuOptions}
              value={skuCode}
              onChange={setSkuCode}
              disabled={Boolean(preset?.skuCode)}
              placeholder="选择 SKU"
            />
          </div>

          {mode === "adjustment" && (
            <div className="space-y-1.5">
              <Label htmlFor="inv-op-qty-type">库存数量桶</Label>
              <select
                id="inv-op-qty-type"
                value={qtyType}
                onChange={(e) => setQtyType(e.target.value as QtyType)}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                {InventoryQtyTypeSchema.options.map((t) => (
                  <option key={t} value={t}>
                    {InventoryQtyTypeLabels[t] ?? t}
                  </option>
                ))}
              </select>
            </div>
          )}

          <Field
            id="inv-op-quantity"
            label={meta.qtyLabel}
            type="number"
            required
            min={mode === "adjustment" ? undefined : 1}
            value={quantity}
            onChange={setQuantity}
          />

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="inv-op-ref-code"
              label="关联单号"
              required
              value={referenceCode}
              onChange={setReferenceCode}
            />
            <Field
              id="inv-op-ref-type"
              label="来源类型"
              value={referenceType}
              onChange={setReferenceType}
            />
          </div>

          {error && <p className="text-destructive text-sm">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "提交中…" : `确认${meta.title}`}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
