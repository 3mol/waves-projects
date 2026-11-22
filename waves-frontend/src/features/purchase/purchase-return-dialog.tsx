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
import { createPurchaseReturn } from "@/lib/api/purchase"
import { useAllSkus } from "@/lib/queries/use-goods"
import { usePurchaseOrderOptions, useSupplierOptions } from "@/lib/queries/use-purchase"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

type ReturnRow = {
  key: number
  skuCode: string
  receivedHint?: number
  quantity: number
  unitPrice: string
}

function defaultPrCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `PR-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

function buildRowsFromPo(po: PurchaseOrderResponse): ReturnRow[] {
  return po.items
    .filter((it) => it.receivedQuantity > 0)
    .map((it, idx) => ({
      key: Date.now() + idx,
      skuCode: it.skuCode,
      receivedHint: it.receivedQuantity,
      quantity: it.receivedQuantity,
      unitPrice: String(it.unitPrice),
    }))
}

export function PurchaseReturnDialog({
  open,
  onOpenChange,
  defaultPo,
  defaultSupplierCode,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  defaultPo?: PurchaseOrderResponse | null
  defaultSupplierCode?: string
}) {
  const queryClient = useQueryClient()
  const { data: suppliers } = useSupplierOptions(open)
  const { data: poCandidates } = usePurchaseOrderOptions(
    ["PARTIAL_RECEIVED", "FULLY_RECEIVED", "CLOSED"],
    open,
  )
  const { data: allSkus } = useAllSkus()

  const [code, setCode] = useState("")
  const [linkedPoCode, setLinkedPoCode] = useState("")
  const [supplierCode, setSupplierCode] = useState("")
  const [rows, setRows] = useState<ReturnRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setCode(defaultPrCode())
    setError(null)
    if (defaultPo) {
      setLinkedPoCode(defaultPo.purchaseOrderCode)
      setSupplierCode(defaultPo.supplierCode)
      const built = buildRowsFromPo(defaultPo)
      setRows(
        built.length > 0 ? built : [{ key: Date.now(), skuCode: "", quantity: 1, unitPrice: "0" }],
      )
    } else {
      setLinkedPoCode("")
      setSupplierCode(defaultSupplierCode ?? "")
      setRows([{ key: Date.now(), skuCode: "", quantity: 1, unitPrice: "0" }])
    }
  }, [open, defaultPo, defaultSupplierCode])

  const poList = useMemo(() => {
    const base = poCandidates ?? []
    const filtered = defaultSupplierCode
      ? base.filter((p) => p.supplierCode === defaultSupplierCode)
      : base
    if (defaultPo && !filtered.some((p) => p.purchaseOrderCode === defaultPo.purchaseOrderCode)) {
      return [defaultPo, ...filtered]
    }
    return filtered
  }, [poCandidates, defaultPo, defaultSupplierCode])

  const poOptions: ComboboxOption[] = useMemo(
    () =>
      poList.map((po) => ({
        value: po.purchaseOrderCode,
        label: `供应商 ${po.supplierCode}`,
      })),
    [poList],
  )

  const supplierOptions: ComboboxOption[] = useMemo(
    () =>
      (suppliers ?? [])
        .filter((s) => s.status === 1 || s.code === supplierCode)
        .map((s) => ({ value: s.code, label: s.name })),
    [suppliers, supplierCode],
  )

  const selectedPo = useMemo(
    () => poList.find((p) => p.purchaseOrderCode === linkedPoCode) ?? null,
    [poList, linkedPoCode],
  )

  const skuPriceMap = useMemo(
    () => new Map((allSkus ?? []).map((s) => [s.skuCode, String(s.price)])),
    [allSkus],
  )

  const skuOptions: ComboboxOption[] = useMemo(() => {
    if (selectedPo) {
      return selectedPo.items
        .filter((it) => it.receivedQuantity > 0)
        .map((it) => ({
          value: it.skuCode,
          label: `已收 ${it.receivedQuantity}`,
        }))
    }
    return (allSkus ?? []).map((s) => ({ value: s.skuCode, label: s.name }))
  }, [selectedPo, allSkus])

  function handleSelectPo(poCode: string) {
    setLinkedPoCode(poCode)
    const po = poList.find((p) => p.purchaseOrderCode === poCode)
    if (!po) return
    setSupplierCode(po.supplierCode)
    const built = buildRowsFromPo(po)
    setRows(built)
  }

  function clearLinkedPo() {
    setLinkedPoCode("")
    setRows([{ key: Date.now(), skuCode: "", quantity: 1, unitPrice: "0" }])
  }

  function updateRow(key: number, patch: Partial<ReturnRow>) {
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

  const valid = code.trim() !== "" && supplierCode !== "" && rowsValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const trimmedCode = code.trim()
      await createPurchaseReturn({
        returnCode: trimmedCode,
        supplierCode,
        purchaseOrderCode: linkedPoCode || null,
        items: rows.map((r) => ({
          skuCode: r.skuCode,
          quantity: r.quantity,
          unitPrice: Number(r.unitPrice),
        })),
      })
      toast.success(`采购退货单 ${trimmedCode} 已创建`)
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["purchase-return"] })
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
          <DialogTitle>新建采购退货单</DialogTitle>
          <DialogDescription>
            可关联已收货采购单（确认退货时自动扣减原收货仓库存并冲抵应付），或创建无源退货单
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="pr-code"
              label="退货单编码"
              required
              value={code}
              onChange={setCode}
              placeholder="PR-20261122-001"
            />
            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <span className="text-sm font-medium">关联采购单（可选）</span>
                {linkedPoCode && !defaultPo && (
                  <button
                    type="button"
                    onClick={clearLinkedPo}
                    className="text-muted-foreground hover:text-foreground text-xs"
                  >
                    清除关联
                  </button>
                )}
              </div>
              <Combobox
                options={poOptions}
                value={linkedPoCode}
                onChange={handleSelectPo}
                disabled={Boolean(defaultPo)}
                placeholder="选择已收货采购单"
                emptyText="暂无可退货采购单"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">供应商 *</span>
            <Combobox
              options={supplierOptions}
              value={supplierCode}
              onChange={setSupplierCode}
              disabled={Boolean(linkedPoCode)}
              placeholder="选择供应商"
              emptyText="暂无可用供应商"
            />
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">退货明细 *</span>
              {!selectedPo && (
                <Button type="button" variant="outline" size="sm" onClick={addRow}>
                  <PlusIcon className="size-3.5" />
                  添加明细
                </Button>
              )}
            </div>
            <div className="overflow-hidden rounded-lg border">
              <Table>
                <TableHeader>
                  <TableRow className="bg-muted/50 hover:bg-muted/50">
                    <TableHead>SKU</TableHead>
                    {selectedPo && <TableHead className="w-24 text-right">已收上限</TableHead>}
                    <TableHead className="w-28 text-right">退货数量</TableHead>
                    <TableHead className="w-32 text-right">退货单价</TableHead>
                    <TableHead className="w-28 text-right">小计</TableHead>
                    <TableHead className="w-12" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((r) => {
                    const subtotal = (Number(r.unitPrice) || 0) * r.quantity
                    return (
                      <TableRow key={r.key}>
                        <TableCell>
                          <Combobox
                            options={skuOptions}
                            value={r.skuCode}
                            onChange={(v) => {
                              const poIt = selectedPo?.items.find((it) => it.skuCode === v)
                              updateRow(r.key, {
                                skuCode: v,
                                receivedHint: poIt?.receivedQuantity,
                                quantity: poIt?.receivedQuantity ?? r.quantity,
                                unitPrice: poIt
                                  ? String(poIt.unitPrice)
                                  : r.unitPrice === "0" || r.unitPrice === ""
                                    ? (skuPriceMap.get(v) ?? "0")
                                    : r.unitPrice,
                              })
                            }}
                            placeholder="选择 SKU"
                            emptyText="暂无可选 SKU"
                          />
                        </TableCell>
                        {selectedPo && (
                          <TableCell className="text-muted-foreground text-right font-mono text-xs">
                            {r.receivedHint ?? "—"}
                          </TableCell>
                        )}
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={1}
                            max={r.receivedHint}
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
                  {rows.length === 0 && (
                    <TableRow>
                      <TableCell
                        colSpan={selectedPo ? 6 : 5}
                        className="text-muted-foreground py-4 text-center text-sm"
                      >
                        所选采购单暂无已收货 SKU 可退
                      </TableCell>
                    </TableRow>
                  )}
                </TableBody>
              </Table>
            </div>
            <div className="flex justify-end text-sm">
              <span className="text-muted-foreground mr-2">退货总额：</span>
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
              {submitting ? "创建中…" : "创建退货单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
