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
import { ApiError } from "@/lib/api/client"
import { createSettlementItem } from "@/lib/api/settlement"
import { useLogisticsChannelOptions } from "@/lib/queries/use-logistics"
import { useSupplierOptions } from "@/lib/queries/use-purchase"
import {
  CounterpartyTypeLabels,
  CounterpartyTypeSchema,
  SettlementDirectionLabels,
  SettlementDirectionSchema,
  SettlementSourceTypeLabels,
  SettlementSourceTypeSchema,
} from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type SettlementDirection = z.infer<typeof SettlementDirectionSchema>
type CounterpartyType = z.infer<typeof CounterpartyTypeSchema>
type SettlementSourceType = z.infer<typeof SettlementSourceTypeSchema>

function defaultSiCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `SI-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function SettlementItemDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const [counterpartyType, setCounterpartyType] = useState<CounterpartyType>("SUPPLIER")
  const { data: suppliers } = useSupplierOptions(open && counterpartyType === "SUPPLIER")
  const { data: channels } = useLogisticsChannelOptions(open && counterpartyType === "LOGISTICS")

  const [itemCode, setItemCode] = useState("")
  const [direction, setDirection] = useState<SettlementDirection>("PAYABLE")
  const [counterpartyCode, setCounterpartyCode] = useState("")
  const [sourceType, setSourceType] = useState<SettlementSourceType>("PURCHASE_INBOUND")
  const [sourceCode, setSourceCode] = useState("")
  const [amount, setAmount] = useState("")
  const [quantity, setQuantity] = useState("")
  const [unitPrice, setUnitPrice] = useState("")
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    setItemCode(defaultSiCode())
    setDirection("PAYABLE")
    setCounterpartyType("SUPPLIER")
    setCounterpartyCode("")
    setSourceType("PURCHASE_INBOUND")
    setSourceCode("")
    setAmount("")
    setQuantity("")
    setUnitPrice("")
    setRemark("")
  }, [open])

  const directionOptions: ComboboxOption[] = useMemo(
    () =>
      SettlementDirectionSchema.options.map((d) => ({
        value: d,
        label: SettlementDirectionLabels[d] ?? d,
      })),
    [],
  )

  const counterpartyTypeOptions: ComboboxOption[] = useMemo(
    () =>
      CounterpartyTypeSchema.options.map((t) => ({
        value: t,
        label: CounterpartyTypeLabels[t] ?? t,
      })),
    [],
  )

  const sourceTypeOptions: ComboboxOption[] = useMemo(
    () =>
      SettlementSourceTypeSchema.options.map((s) => ({
        value: s,
        label: SettlementSourceTypeLabels[s] ?? s,
      })),
    [],
  )

  const counterpartyOptions: ComboboxOption[] = useMemo(() => {
    if (counterpartyType === "SUPPLIER") {
      return (suppliers ?? [])
        .filter((s) => s.status === 1)
        .map((s) => ({ value: s.code, label: s.name }))
    }
    if (counterpartyType === "LOGISTICS") {
      return (channels ?? []).map((c) => ({ value: c.code, label: `${c.name}（${c.carrier}）` }))
    }
    return []
  }, [counterpartyType, suppliers, channels])

  const amt = Number(amount)
  const valid =
    itemCode.trim() !== "" &&
    counterpartyCode.trim() !== "" &&
    sourceCode.trim() !== "" &&
    amount.trim() !== "" &&
    Number.isFinite(amt)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await createSettlementItem({
        itemCode: itemCode.trim(),
        direction,
        counterpartyType,
        counterpartyCode: counterpartyCode.trim(),
        sourceType,
        sourceCode: sourceCode.trim(),
        amount: amt,
        quantity: quantity.trim() ? Number(quantity) : null,
        unitPrice: unitPrice.trim() ? Number(unitPrice) : null,
        remark: remark.trim() || null,
      })
      toast.success(`结算明细 ${itemCode.trim()} 已录入`)
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["settlement-item"] })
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
          <DialogTitle>手工录入结算明细</DialogTitle>
          <DialogDescription>
            录入的未出账明细将在新建同方向、同对手方结算单时自动被吸纳。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field id="si-code" label="明细编码" required value={itemCode} onChange={setItemCode} />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">收付方向 *</span>
              <Combobox
                options={directionOptions}
                value={direction}
                onChange={(v) => setDirection((v as SettlementDirection) || "PAYABLE")}
              />
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">对手方类型 *</span>
              <Combobox
                options={counterpartyTypeOptions}
                value={counterpartyType}
                onChange={(v) => {
                  setCounterpartyType((v as CounterpartyType) || "SUPPLIER")
                  setCounterpartyCode("")
                }}
              />
            </div>
            {counterpartyType === "SUPPLIER" || counterpartyType === "LOGISTICS" ? (
              <div className="space-y-1.5">
                <span className="text-sm font-medium">对手方 *</span>
                <Combobox
                  options={counterpartyOptions}
                  value={counterpartyCode}
                  onChange={setCounterpartyCode}
                  placeholder="选择对手方"
                />
              </div>
            ) : (
              <Field
                id="si-cp"
                label="对手方编码"
                required
                value={counterpartyCode}
                onChange={setCounterpartyCode}
              />
            )}
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">来源类型 *</span>
              <Combobox
                options={sourceTypeOptions}
                value={sourceType}
                onChange={(v) => setSourceType((v as SettlementSourceType) || "PURCHASE_INBOUND")}
              />
            </div>
            <Field
              id="si-source-code"
              label="来源单号"
              required
              value={sourceCode}
              onChange={setSourceCode}
              placeholder="如：IB-RO-001 / SO-001"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-3">
            <Field
              id="si-amount"
              label="金额（¥）"
              required
              type="number"
              step="0.01"
              value={amount}
              onChange={setAmount}
            />
            <Field
              id="si-qty"
              label="数量（可选）"
              type="number"
              step="0.01"
              value={quantity}
              onChange={setQuantity}
            />
            <Field
              id="si-price"
              label="单价（可选）"
              type="number"
              step="0.01"
              value={unitPrice}
              onChange={setUnitPrice}
            />
          </div>

          <Field
            id="si-remark"
            label="备注"
            value={remark}
            onChange={setRemark}
            placeholder="可选，如调账原因"
          />

          {error && (
            <div className="border-destructive/30 bg-destructive/5 text-destructive rounded-lg border px-3 py-2 text-sm">
              {error}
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
              {submitting ? "提交中…" : "录入明细"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
