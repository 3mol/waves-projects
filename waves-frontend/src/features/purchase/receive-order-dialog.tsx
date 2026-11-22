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
import { createReceiveOrder } from "@/lib/api/purchase"
import { useWarehouseOptions } from "@/lib/queries/use-inventory"
import { usePurchaseOrderOptions } from "@/lib/queries/use-purchase"
import type { PurchaseOrderResponse } from "@/lib/schemas/purchase"
import { useQueryClient } from "@tanstack/react-query"
import { Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

type ReceiveItemRow = {
  key: number
  purchaseOrderCode: string
  skuCode: string
  remaining: number
  quantity: number
}

function defaultRoCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `RO-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

function buildRowsFromPo(po: PurchaseOrderResponse): ReceiveItemRow[] {
  return po.items
    .map((it, idx) => {
      const remaining = Math.max(0, it.quantity - it.receivedQuantity)
      return {
        key: Date.now() + idx,
        purchaseOrderCode: po.purchaseOrderCode,
        skuCode: it.skuCode,
        remaining,
        quantity: remaining,
      }
    })
    .filter((r) => r.remaining > 0)
}

export function ReceiveOrderDialog({
  open,
  onOpenChange,
  defaultPo,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  defaultPo?: PurchaseOrderResponse | null
}) {
  const queryClient = useQueryClient()
  const { data: warehousePage } = useWarehouseOptions(open)
  const { data: receivablePos } = usePurchaseOrderOptions(
    ["SHIPPED", "PARTIAL_RECEIVED"],
    open && !defaultPo,
  )

  const [code, setCode] = useState("")
  const [selectedPoCode, setSelectedPoCode] = useState("")
  const [supplierCode, setSupplierCode] = useState("")
  const [warehouseCode, setWarehouseCode] = useState("")
  const [rows, setRows] = useState<ReceiveItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setCode(defaultRoCode())
    setWarehouseCode("")
    setError(null)
    if (defaultPo) {
      setSelectedPoCode(defaultPo.purchaseOrderCode)
      setSupplierCode(defaultPo.supplierCode)
      setRows(buildRowsFromPo(defaultPo))
    } else {
      setSelectedPoCode("")
      setSupplierCode("")
      setRows([])
    }
  }, [open, defaultPo])

  const poList = useMemo(() => {
    const list = receivablePos ?? []
    if (defaultPo && !list.some((p) => p.purchaseOrderCode === defaultPo.purchaseOrderCode)) {
      return [defaultPo, ...list]
    }
    return list
  }, [receivablePos, defaultPo])

  const poOptions: ComboboxOption[] = useMemo(
    () =>
      poList.map((po) => ({
        value: po.purchaseOrderCode,
        label: `供应商 ${po.supplierCode}`,
      })),
    [poList],
  )

  const warehouseOptions: ComboboxOption[] = useMemo(
    () =>
      (warehousePage?.content ?? [])
        .filter((w) => w.status === 1)
        .map((w) => ({ value: w.code, label: w.name })),
    [warehousePage],
  )

  function handleSelectPo(poCode: string) {
    setSelectedPoCode(poCode)
    const po = poList.find((p) => p.purchaseOrderCode === poCode)
    if (!po) return
    setSupplierCode(po.supplierCode)
    setRows(buildRowsFromPo(po))
  }

  function updateQty(key: number, qty: number) {
    setRows((prev) => prev.map((r) => (r.key === key ? { ...r, quantity: Math.max(1, qty) } : r)))
  }

  function removeRow(key: number) {
    setRows((prev) => prev.filter((r) => r.key !== key))
  }

  const valid =
    code.trim() !== "" &&
    selectedPoCode !== "" &&
    supplierCode !== "" &&
    warehouseCode !== "" &&
    rows.length > 0 &&
    rows.every((r) => r.quantity >= 1 && r.quantity <= r.remaining)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const trimmedCode = code.trim()
      await createReceiveOrder({
        receiveOrderCode: trimmedCode,
        supplierCode,
        warehouseCode,
        items: rows.map((r) => ({
          purchaseOrderCode: r.purchaseOrderCode,
          skuCode: r.skuCode,
          quantity: r.quantity,
        })),
      })
      toast.success(`收货单 ${trimmedCode} 已创建`)
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["receive-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-2xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>新建收货单</DialogTitle>
          <DialogDescription>
            针对「已发运 / 部分收货」采购单登记到仓收货单（草稿，确认收货后生成入库单并扣减待收量）
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ro-code"
              label="收货单编码"
              required
              value={code}
              onChange={setCode}
              placeholder="RO-20261122-001"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">收货仓库 *</span>
              <Combobox
                options={warehouseOptions}
                value={warehouseCode}
                onChange={setWarehouseCode}
                placeholder="选择收货仓库"
                emptyText="暂无可用仓库"
              />
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">采购单 *</span>
              <Combobox
                options={poOptions}
                value={selectedPoCode}
                onChange={handleSelectPo}
                disabled={Boolean(defaultPo)}
                placeholder="选择待收货采购单"
                emptyText="暂无「已发运 / 部分收货」采购单"
              />
            </div>
            <Field
              id="ro-supplier"
              label="供应商编码"
              disabled
              value={supplierCode}
              onChange={setSupplierCode}
              placeholder="选定采购单后自动带出"
            />
          </div>

          {selectedPoCode && (
            <div className="space-y-2">
              <span className="text-sm font-medium">本次收货明细 *</span>
              <div className="overflow-hidden rounded-lg border">
                <Table>
                  <TableHeader>
                    <TableRow className="bg-muted/50 hover:bg-muted/50">
                      <TableHead>SKU</TableHead>
                      <TableHead className="w-24 text-right">待收余量</TableHead>
                      <TableHead className="w-32 text-right">本次收货</TableHead>
                      <TableHead className="w-12" />
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {rows.map((r) => (
                      <TableRow key={r.key}>
                        <TableCell className="font-mono text-xs">{r.skuCode}</TableCell>
                        <TableCell className="text-muted-foreground text-right font-mono text-xs">
                          {r.remaining}
                        </TableCell>
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={1}
                            max={r.remaining}
                            value={r.quantity}
                            onChange={(e) => updateQty(r.key, Number(e.target.value) || 1)}
                            className="h-9 text-right font-mono"
                          />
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
                    ))}
                    {rows.length === 0 && (
                      <TableRow>
                        <TableCell
                          colSpan={4}
                          className="text-muted-foreground py-4 text-center text-sm"
                        >
                          该采购单无可收货余量
                        </TableCell>
                      </TableRow>
                    )}
                  </TableBody>
                </Table>
              </div>
            </div>
          )}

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
              {submitting ? "创建中…" : "创建收货单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
