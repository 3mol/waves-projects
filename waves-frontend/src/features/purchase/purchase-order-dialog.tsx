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
import { createPurchaseOrder, updatePurchaseOrderByCode } from "@/lib/api/purchase"
import { useAllSkus } from "@/lib/queries/use-goods"
import { useSupplierOptions } from "@/lib/queries/use-purchase"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

type PoItemRow = {
  key: number
  skuCode: string
  quantity: number
  unitPrice: string
}

function defaultPoCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `PO-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function PurchaseOrderDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial?: PurchaseOrderResponse | null
}) {
  const isEdit = Boolean(initial)
  const queryClient = useQueryClient()
  const { data: suppliers } = useSupplierOptions(open)
  const { data: allSkus } = useAllSkus()

  const [code, setCode] = useState("")
  const [supplierCode, setSupplierCode] = useState("")
  const [rows, setRows] = useState<PoItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.purchaseOrderCode)
      setSupplierCode(initial.supplierCode)
      setRows(
        initial.items.map((it, idx) => ({
          key: Date.now() + idx,
          skuCode: it.skuCode,
          quantity: it.quantity,
          unitPrice: String(it.unitPrice),
        })),
      )
    } else {
      setCode(defaultPoCode())
      setSupplierCode("")
      setRows([{ key: Date.now(), skuCode: "", quantity: 1, unitPrice: "0" }])
    }
  }, [open, initial])

  const supplierOptions: ComboboxOption[] = useMemo(() => {
    const list = (suppliers ?? [])
      .filter((s) => s.status === 1 || s.code === initial?.supplierCode)
      .map((s) => ({ value: s.code, label: s.name }))
    if (initial && !list.some((opt) => opt.value === initial.supplierCode)) {
      list.unshift({ value: initial.supplierCode, label: initial.supplierCode })
    }
    return list
  }, [suppliers, initial])

  const skuPriceMap = useMemo(
    () => new Map((allSkus ?? []).map((s) => [s.skuCode, String(s.price)])),
    [allSkus],
  )

  const skuOptions: ComboboxOption[] = useMemo(
    () => (allSkus ?? []).map((s) => ({ value: s.skuCode, label: s.name })),
    [allSkus],
  )

  function updateRow(key: number, patch: Partial<PoItemRow>) {
    setRows((prev) => prev.map((r) => (r.key === key ? { ...r, ...patch } : r)))
  }

  function addRow() {
    setRows((prev) => [
      ...prev,
      { key: Date.now() + prev.length, skuCode: "", quantity: 1, unitPrice: "0" },
    ])
  }

  function removeRow(key: number) {
    setRows((prev) => (prev.length <= 1 ? prev : prev.filter((r) => r.key !== key)))
  }

  const totalAmount = rows.reduce((sum, r) => {
    const p = Number(r.unitPrice)
    if (!Number.isFinite(p) || p < 0 || r.quantity < 1) return sum
    return sum + p * r.quantity
  }, 0)

  const rowsValid =
    rows.length > 0 &&
    rows.every((r) => {
      const p = Number(r.unitPrice)
      return (
        r.skuCode.trim() !== "" &&
        r.quantity >= 1 &&
        r.unitPrice.trim() !== "" &&
        Number.isFinite(p) &&
        p >= 0
      )
    })

  const valid = (isEdit || code.trim() !== "") && supplierCode !== "" && rowsValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    const items = rows.map((r) => ({
      skuCode: r.skuCode,
      quantity: r.quantity,
      unitPrice: Number(r.unitPrice),
    }))
    try {
      if (isEdit && initial) {
        await updatePurchaseOrderByCode(initial.purchaseOrderCode, { supplierCode, items })
        toast.success(`采购单 ${initial.purchaseOrderCode} 已更新`)
      } else {
        await createPurchaseOrder({ purchaseOrderCode: code.trim(), supplierCode, items })
        toast.success(`采购单 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-analysis"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-3xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>
            {isEdit ? `编辑采购单 · ${initial?.purchaseOrderCode}` : "新建采购单"}
          </DialogTitle>
          <DialogDescription>
            {isEdit
              ? "仅草稿（DRAFT）状态支持调整供应商与采购明细"
              : "填写采购单编码、供应商与采购 SKU 明细，保存为草稿"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="po-code"
              label="采购单编码"
              required
              disabled={isEdit}
              value={code}
              onChange={setCode}
              placeholder="PO-20261122-001"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">供应商 *</span>
              <Combobox
                options={supplierOptions}
                value={supplierCode}
                onChange={setSupplierCode}
                placeholder="选择供应商"
                emptyText="暂无可用供应商（请先在「供应商」创建）"
              />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">采购明细 *</span>
              <Button type="button" variant="outline" size="sm" onClick={addRow}>
                <PlusIcon className="size-3.5" />
                添加明细
              </Button>
            </div>
            <div className="overflow-hidden rounded-lg border">
              <Table>
                <TableHeader>
                  <TableRow className="bg-muted/50 hover:bg-muted/50">
                    <TableHead>SKU</TableHead>
                    <TableHead className="w-28 text-right">采购数量</TableHead>
                    <TableHead className="w-32 text-right">单价</TableHead>
                    <TableHead className="w-28 text-right">小计</TableHead>
                    <TableHead className="w-12" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((r) => {
                    const usedByOther = new Set(
                      rows
                        .filter((other) => other.key !== r.key && other.skuCode !== "")
                        .map((other) => other.skuCode),
                    )
                    const rowSkuOptions = skuOptions.filter(
                      (opt) => opt.value === r.skuCode || !usedByOther.has(opt.value),
                    )
                    const subtotal = (Number(r.unitPrice) || 0) * r.quantity
                    return (
                      <TableRow key={r.key}>
                        <TableCell>
                          <Combobox
                            options={rowSkuOptions}
                            value={r.skuCode}
                            onChange={(v) =>
                              updateRow(r.key, {
                                skuCode: v,
                                unitPrice:
                                  r.unitPrice === "0" || r.unitPrice === ""
                                    ? (skuPriceMap.get(v) ?? "0")
                                    : r.unitPrice,
                              })
                            }
                            placeholder="选择 SKU"
                            emptyText="暂无可选 SKU"
                          />
                        </TableCell>
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={1}
                            value={r.quantity}
                            onChange={(e) =>
                              updateRow(r.key, {
                                quantity: Math.max(1, Number(e.target.value) || 1),
                              })
                            }
                            className="h-9 text-right font-mono"
                          />
                        </TableCell>
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={0}
                            step="0.01"
                            value={r.unitPrice}
                            onChange={(e) => updateRow(r.key, { unitPrice: e.target.value })}
                            className="h-9 text-right font-mono"
                          />
                        </TableCell>
                        <TableCell className="text-right font-mono text-xs">
                          {formatMoney(Number.isFinite(subtotal) ? subtotal : 0)}
                        </TableCell>
                        <TableCell className="text-right">
                          <Button
                            type="button"
                            variant="ghost"
                            size="icon"
                            className="size-8"
                            disabled={rows.length <= 1}
                            onClick={() => removeRow(r.key)}
                          >
                            <Trash2Icon className="size-4" />
                          </Button>
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </div>
            <div className="flex justify-end text-sm">
              <span className="text-muted-foreground mr-2">合计金额：</span>
              <span className="font-mono font-semibold">{formatMoney(totalAmount)}</span>
            </div>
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
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建采购单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
