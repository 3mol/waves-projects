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
import { ApiError } from "@/lib/api/client"
import { createSettlementOrder } from "@/lib/api/settlement"
import { useLogisticsChannelOptions } from "@/lib/queries/use-logistics"
import { useSupplierOptions } from "@/lib/queries/use-purchase"
import {
  CounterpartyTypeLabels,
  CounterpartyTypeSchema,
  SettlementDirectionLabels,
  SettlementDirectionSchema,
} from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type SettlementDirection = z.infer<typeof SettlementDirectionSchema>
type CounterpartyType = z.infer<typeof CounterpartyTypeSchema>

function pad2(n: number): string {
  return String(n).padStart(2, "0")
}

function defaultSetCode(): string {
  const now = new Date()
  return `SET-${now.getFullYear()}${pad2(now.getMonth() + 1)}${pad2(now.getDate())}-${pad2(now.getHours())}${pad2(now.getMinutes())}${pad2(now.getSeconds())}`
}

function formatDateInput(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`
}

export function SettlementOrderDialog({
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

  const [code, setCode] = useState("")
  const [direction, setDirection] = useState<SettlementDirection>("PAYABLE")
  const [counterpartyCode, setCounterpartyCode] = useState("")
  const [counterpartyName, setCounterpartyName] = useState("")
  const [periodStart, setPeriodStart] = useState("")
  const [periodEnd, setPeriodEnd] = useState("")
  const [currencyCode, setCurrencyCode] = useState("CNY")
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    const now = new Date()
    const monthStart = new Date(now.getFullYear(), now.getMonth(), 1)
    setError(null)
    setCode(defaultSetCode())
    setDirection("PAYABLE")
    setCounterpartyType("SUPPLIER")
    setCounterpartyCode("")
    setCounterpartyName("")
    setPeriodStart(formatDateInput(monthStart))
    setPeriodEnd(formatDateInput(now))
    setCurrencyCode("CNY")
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

  function handleCounterpartyTypeChange(nextType: CounterpartyType) {
    setCounterpartyType(nextType)
    setCounterpartyCode("")
    setCounterpartyName("")
  }

  function handleSelectCounterparty(nextCode: string) {
    setCounterpartyCode(nextCode)
    if (counterpartyType === "SUPPLIER") {
      const s = (suppliers ?? []).find((x) => x.code === nextCode)
      if (s) setCounterpartyName(s.name)
    } else if (counterpartyType === "LOGISTICS") {
      const c = (channels ?? []).find((x) => x.code === nextCode)
      if (c) setCounterpartyName(c.name)
    }
  }

  const periodValid = periodStart !== "" && periodEnd !== "" && periodStart <= periodEnd
  const valid = code.trim() !== "" && counterpartyCode.trim() !== "" && periodValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await createSettlementOrder({
        settlementOrderCode: code.trim(),
        direction,
        counterpartyType,
        counterpartyCode: counterpartyCode.trim(),
        counterpartyName: counterpartyName.trim() || counterpartyCode.trim(),
        periodStart,
        periodEnd,
        currencyCode: currencyCode.trim().toUpperCase() || undefined,
        remark: remark.trim() || null,
      })
      toast.success(`结算单 ${code.trim()} 已创建，并已自动吸纳对应未出账明细`)
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["settlement-order"] }),
        queryClient.invalidateQueries({ queryKey: ["settlement-item"] }),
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
          <DialogTitle>新建结算单</DialogTitle>
          <DialogDescription>
            创建结算单后，系统会自动汇入该对手方与收付方向下的全部未出账结算明细。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="set-code"
              label="结算单号"
              required
              value={code}
              onChange={setCode}
              placeholder="SET-20261122-001"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">收付方向 *</span>
              <Combobox
                options={directionOptions}
                value={direction}
                onChange={(v) => setDirection((v as SettlementDirection) || "PAYABLE")}
                placeholder="选择方向"
              />
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">对手方类型 *</span>
              <Combobox
                options={counterpartyTypeOptions}
                value={counterpartyType}
                onChange={(v) =>
                  handleCounterpartyTypeChange((v as CounterpartyType) || "SUPPLIER")
                }
                placeholder="选择类型"
              />
            </div>
            {counterpartyType === "SUPPLIER" || counterpartyType === "LOGISTICS" ? (
              <div className="space-y-1.5">
                <span className="text-sm font-medium">对手方 *</span>
                <Combobox
                  options={counterpartyOptions}
                  value={counterpartyCode}
                  onChange={handleSelectCounterparty}
                  placeholder={counterpartyType === "SUPPLIER" ? "选择供应商" : "选择物流渠道"}
                  emptyText={
                    counterpartyType === "SUPPLIER"
                      ? "暂无供应商（请先在「供应商」创建）"
                      : "暂无物流渠道（请先在「物流渠道」创建）"
                  }
                />
              </div>
            ) : (
              <Field
                id="set-cp-code"
                label="对手方编码"
                required
                value={counterpartyCode}
                onChange={setCounterpartyCode}
                placeholder="如客户/平台编码"
              />
            )}
          </div>

          <Field
            id="set-cp-name"
            label="对手方名称"
            value={counterpartyName}
            onChange={setCounterpartyName}
            placeholder="默认使用所选名称或编码"
          />

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <label htmlFor="set-start" className="text-sm font-medium">
                账期开始 *
              </label>
              <Input
                id="set-start"
                type="date"
                value={periodStart}
                onChange={(e) => setPeriodStart(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1.5">
              <label htmlFor="set-end" className="text-sm font-medium">
                账期结束 *
              </label>
              <Input
                id="set-end"
                type="date"
                value={periodEnd}
                onChange={(e) => setPeriodEnd(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="set-currency"
              label="币种"
              value={currencyCode}
              onChange={(v) => setCurrencyCode(v.toUpperCase())}
              placeholder="默认 CNY，如 USD / EUR"
            />
            <Field
              id="set-remark"
              label="备注"
              value={remark}
              onChange={setRemark}
              placeholder="可选，如月结账单备注"
            />
          </div>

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
              {submitting ? "创建中…" : "创建结算单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
