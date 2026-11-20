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
import { createTransferOrder } from "@/lib/api/transfer"
import { useWarehouseList } from "@/lib/queries/use-inventory"
import { useTransferPlanList } from "@/lib/queries/use-transfer"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

type ItemRow = { key: number; skuCode: string; quantity: number }

/**
 * 新建调拨单（DRAFT）：确认时后端经 PlanQuotaGuard 校验计划额度
 * （计划须 SUBMITTED/PERFORMING 且各 (目的仓, SKU) 键余量足够），
 * 这里前端只做基本形态校验，额度语义交给后端（错误文案含键与余量）。
 */
export function TransferOrderCreateDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const { content: plans } = useTransferPlanList()
  const { content: warehouses } = useWarehouseList()
  const queryClient = useQueryClient()

  const [code, setCode] = useState("")
  const [planCode, setPlanCode] = useState("")
  const [fromWarehouse, setFromWarehouse] = useState("")
  const [toWarehouse, setToWarehouse] = useState("")
  const [remark, setRemark] = useState("")
  const [items, setItems] = useState<ItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setCode("")
      setPlanCode("")
      setFromWarehouse("")
      setToWarehouse("")
      setRemark("")
      setItems([{ key: 1, skuCode: "", quantity: 1 }])
      setSubmitError(null)
    }
  }, [open])

  // 只有已提交/执行中的计划可被确认占用（5024），创建时即过滤
  const planOptions: ComboboxOption[] = (plans ?? [])
    .filter((p) => p.status === "SUBMITTED" || p.status === "PERFORMING")
    .map((p) => ({ value: p.transferPlanCode, label: p.transferPlanCode }))

  const warehouseOptions: ComboboxOption[] = (warehouses ?? []).map((w) => ({
    value: w.code,
    label: w.name,
  }))

  const validItems = items.filter((it) => it.skuCode.trim() !== "" && it.quantity >= 1)
  const valid =
    code.trim() !== "" &&
    planCode !== "" &&
    fromWarehouse !== "" &&
    toWarehouse !== "" &&
    fromWarehouse !== toWarehouse &&
    validItems.length > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      await createTransferOrder({
        transferOrderCode: code.trim(),
        transferPlanCode: planCode,
        fromWarehouseCode: fromWarehouse,
        toWarehouseCode: toWarehouse,
        items: validItems.map((it) => ({ skuCode: it.skuCode.trim(), quantity: it.quantity })),
        remark: remark.trim() || undefined,
      })
      toast.success("调拨单已创建（草稿），确认时校验计划额度")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["transfer-order"] })
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-3xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>新建调拨单</DialogTitle>
          <DialogDescription>
            创建为草稿；「确认」时后端校验计划额度（目的仓×SKU 键须命中批次且余量足够）
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="transferOrderCode"
              label="调拨单编码"
              required
              value={code}
              onChange={setCode}
              placeholder="TO-2026-001"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">调拨计划 *</span>
              <Combobox
                options={planOptions}
                value={planCode}
                onChange={setPlanCode}
                placeholder="选择已提交/执行中的计划"
                emptyText="无可用计划（须先创建并提交调拨计划）"
              />
            </div>
            <div className="space-y-1.5">
              <span className="text-sm font-medium">源仓 *</span>
              <Combobox
                options={warehouseOptions}
                value={fromWarehouse}
                onChange={setFromWarehouse}
                placeholder="选择源仓"
              />
            </div>
            <div className="space-y-1.5">
              <span className="text-sm font-medium">目的仓 *</span>
              <Combobox
                options={warehouseOptions}
                value={toWarehouse}
                onChange={setToWarehouse}
                placeholder="选择目的仓"
              />
            </div>
            <Field id="transferOrderRemark" label="备注" value={remark} onChange={setRemark} />
          </div>

          <div>
            <div className="mb-2 flex items-center justify-between">
              <h4 className="text-sm font-medium">调拨明细</h4>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() =>
                  setItems((its) => [...its, { key: Date.now(), skuCode: "", quantity: 1 }])
                }
              >
                <PlusIcon className="size-4" /> 加一行
              </Button>
            </div>
            <div className="rounded-md border">
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>SKU 编码</TableHead>
                    <TableHead className="w-28">数量</TableHead>
                    <TableHead className="w-10" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {items.map((it) => (
                    <TableRow key={it.key}>
                      <TableCell className="p-1.5">
                        <input
                          className="border-input bg-background h-9 w-full rounded-md border px-3 font-mono text-sm"
                          value={it.skuCode}
                          placeholder="SKU-RED-XL"
                          onChange={(e) =>
                            setItems((its) =>
                              its.map((x) =>
                                x.key === it.key ? { ...x, skuCode: e.target.value } : x,
                              ),
                            )
                          }
                        />
                      </TableCell>
                      <TableCell className="p-1.5">
                        <input
                          type="number"
                          min={1}
                          className="border-input bg-background h-9 w-full rounded-md border px-3 font-mono text-sm"
                          value={it.quantity}
                          onChange={(e) =>
                            setItems((its) =>
                              its.map((x) =>
                                x.key === it.key
                                  ? { ...x, quantity: Number(e.target.value) || 0 }
                                  : x,
                              ),
                            )
                          }
                        />
                      </TableCell>
                      <TableCell className="p-1.5">
                        <Button
                          type="button"
                          variant="ghost"
                          size="icon"
                          disabled={items.length === 1}
                          onClick={() => setItems((its) => its.filter((x) => x.key !== it.key))}
                        >
                          <Trash2Icon className="size-4" />
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          </div>

          {submitError && <p className="text-destructive text-sm">{submitError}</p>}
          <DialogFooter>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "创建中…" : "创建草稿"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
