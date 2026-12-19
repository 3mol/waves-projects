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
import { createPayment } from "@/lib/api/settlement"
import { useSettlementOrderOptions } from "@/lib/queries/use-settlement"
import {
  PaymentChannelLabels,
  PaymentChannelSchema,
  PaymentDirectionLabels,
  SettlementDirectionLabels,
} from "@/lib/schemas/common"
import { type SettlementOrderResponse, previewFxGainLoss } from "@/lib/schemas/settlement"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type PaymentChannel = z.infer<typeof PaymentChannelSchema>

function pad2(n: number): string {
  return String(n).padStart(2, "0")
}

function defaultPayCode(): string {
  const now = new Date()
  return `PAY-${now.getFullYear()}${pad2(now.getMonth() + 1)}${pad2(now.getDate())}-${pad2(now.getHours())}${pad2(now.getMinutes())}${pad2(now.getSeconds())}`
}

function defaultDateTimeLocal(): string {
  const now = new Date()
  return `${now.getFullYear()}-${pad2(now.getMonth() + 1)}-${pad2(now.getDate())}T${pad2(now.getHours())}:${pad2(now.getMinutes())}`
}

export function PaymentDialog({
  open,
  onOpenChange,
  defaultOrder,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  defaultOrder?: SettlementOrderResponse | null
}) {
  const queryClient = useQueryClient()
  const { data: orderOptionsRaw } = useSettlementOrderOptions(open && !defaultOrder)

  const [paymentCode, setPaymentCode] = useState("")
  const [selectedOrderCode, setSelectedOrderCode] = useState("")
  const [amount, setAmount] = useState("")
  const [paidAt, setPaidAt] = useState("")
  const [channel, setChannel] = useState<PaymentChannel>("BANK_TRANSFER")
  const [exchangeRate, setExchangeRate] = useState("")
  const [voucherNo, setVoucherNo] = useState("")
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const selectableOrders = useMemo(
    () =>
      (orderOptionsRaw ?? []).filter(
        (o) =>
          o.status !== "CANCELLED" &&
          o.status !== "CLOSED" &&
          o.status !== "PAID" &&
          Number(o.totalAmount) > Number(o.paidAmount),
      ),
    [orderOptionsRaw],
  )

  const activeOrder = useMemo(() => {
    if (defaultOrder) return defaultOrder
    return selectableOrders.find((o) => o.settlementOrderCode === selectedOrderCode) ?? null
  }, [defaultOrder, selectableOrders, selectedOrderCode])

  const remaining = useMemo(() => {
    if (!activeOrder) return 0
    return Math.max(0, Number(activeOrder.totalAmount) - Number(activeOrder.paidAmount))
  }, [activeOrder])

  useEffect(() => {
    if (!open) return
    setError(null)
    setPaymentCode(defaultPayCode())
    setPaidAt(defaultDateTimeLocal())
    setChannel("BANK_TRANSFER")
    setExchangeRate("")
    setVoucherNo("")
    setRemark("")
    if (defaultOrder) {
      setSelectedOrderCode(defaultOrder.settlementOrderCode)
      const rem = Math.max(0, Number(defaultOrder.totalAmount) - Number(defaultOrder.paidAmount))
      setAmount(rem > 0 ? rem.toFixed(2) : "")
    } else {
      setSelectedOrderCode("")
      setAmount("")
    }
  }, [open, defaultOrder])

  function handleSelectOrder(code: string) {
    setSelectedOrderCode(code)
    const found = selectableOrders.find((o) => o.settlementOrderCode === code)
    if (found) {
      const rem = Math.max(0, Number(found.totalAmount) - Number(found.paidAmount))
      setAmount(rem > 0 ? rem.toFixed(2) : "")
    }
  }

  const orderOptions: ComboboxOption[] = useMemo(
    () =>
      selectableOrders.map((o) => {
        const rem = Math.max(0, Number(o.totalAmount) - Number(o.paidAmount))
        return {
          value: o.settlementOrderCode,
          label: `${o.counterpartyName || o.counterpartyCode} · ${SettlementDirectionLabels[o.direction]} · 未结 ${formatMoney(rem)}`,
        }
      }),
    [selectableOrders],
  )

  const channelOptions: ComboboxOption[] = useMemo(
    () =>
      PaymentChannelSchema.options.map((c) => ({
        value: c,
        label: PaymentChannelLabels[c] ?? c,
      })),
    [],
  )

  const derivedDirection =
    activeOrder?.direction === "RECEIVABLE" ? ("RECEIPT" as const) : ("PAYMENT" as const)

  const amt = Number(amount)
  const parsedRate = exchangeRate.trim() !== "" ? Number(exchangeRate) : null
  const rateValid = parsedRate === null || (Number.isFinite(parsedRate) && parsedRate > 0)
  const fxPreview = useMemo(() => {
    if (!activeOrder || !Number.isFinite(amt) || amt <= 0) return null
    const bookRate = Number(activeOrder.exchangeRate ?? 1)
    const payRate =
      parsedRate != null && Number.isFinite(parsedRate) && parsedRate > 0 ? parsedRate : bookRate
    if (bookRate === payRate && (activeOrder.currencyCode ?? "CNY") === "CNY") return null
    return previewFxGainLoss({
      direction: activeOrder.direction,
      amount: amt,
      bookRate,
      payRate,
    })
  }, [activeOrder, amt, parsedRate])

  const valid =
    paymentCode.trim() !== "" &&
    Boolean(activeOrder) &&
    paidAt.trim() !== "" &&
    Number.isFinite(amt) &&
    amt > 0 &&
    amt <= remaining + 1e-6 &&
    rateValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid || !activeOrder) return
    setSubmitting(true)
    setError(null)
    const normalizedPaidAt = paidAt.length === 16 ? `${paidAt}:00` : paidAt
    try {
      await createPayment({
        paymentCode: paymentCode.trim(),
        settlementOrderCode: activeOrder.settlementOrderCode,
        direction: derivedDirection,
        amount: amt,
        paidAt: normalizedPaidAt,
        channel,
        voucherNo: voucherNo.trim() || null,
        remark: remark.trim() || null,
        exchangeRate: parsedRate,
      })
      toast.success(`已登记${PaymentDirectionLabels[derivedDirection]} ${paymentCode.trim()}`)
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["payment"] }),
        queryClient.invalidateQueries({ queryKey: ["settlement-order"] }),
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
          <DialogTitle>
            {activeOrder ? `登记${PaymentDirectionLabels[derivedDirection]}` : "登记收付款"}
          </DialogTitle>
          <DialogDescription>
            登记后自动累加结算单已付/已收金额，足额结清后结算单推进为 PAID。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          {defaultOrder ? (
            <div className="bg-b2-paper flex items-center justify-between rounded-lg border px-4 py-2.5 text-sm">
              <div>
                <div className="font-mono font-semibold">{defaultOrder.settlementOrderCode}</div>
                <div className="text-muted-foreground text-xs">
                  {defaultOrder.counterpartyName || defaultOrder.counterpartyCode} ·{" "}
                  {PaymentDirectionLabels[derivedDirection]}
                </div>
              </div>
              <div className="text-right">
                <div className="text-muted-foreground text-xs">剩余未结</div>
                <div className="font-mono font-semibold">{formatMoney(remaining)}</div>
              </div>
            </div>
          ) : (
            <div className="space-y-1.5">
              <span className="text-sm font-medium">关联结算单 *</span>
              <Combobox
                options={orderOptions}
                value={selectedOrderCode}
                onChange={handleSelectOrder}
                placeholder="选择未结清结算单"
                emptyText="暂无可登记收付款的未结清结算单"
              />
            </div>
          )}

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="pay-code"
              label="收付款单号"
              required
              value={paymentCode}
              onChange={setPaymentCode}
            />
            <Field
              id="pay-amount"
              label={`金额（¥${activeOrder ? `，≤ ${remaining.toFixed(2)}` : ""}）`}
              required
              type="number"
              min="0.01"
              step="0.01"
              value={amount}
              onChange={setAmount}
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">支付渠道 *</span>
              <Combobox
                options={channelOptions}
                value={channel}
                onChange={(v) => setChannel((v as PaymentChannel) || "BANK_TRANSFER")}
              />
            </div>
            <div className="space-y-1.5">
              <label htmlFor="pay-time" className="text-sm font-medium">
                收付款时间 *
              </label>
              <Input
                id="pay-time"
                type="datetime-local"
                value={paidAt}
                onChange={(e) => setPaidAt(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="pay-rate"
              label={`实付汇率（可选，账面 ${activeOrder?.exchangeRate ?? 1}）`}
              type="number"
              min="0.000001"
              step="0.000001"
              value={exchangeRate}
              onChange={setExchangeRate}
              placeholder="留空默认取账面或当日汇率"
            />
            <Field
              id="pay-voucher"
              label="流水/凭证号"
              value={voucherNo}
              onChange={setVoucherNo}
              placeholder="可选"
            />
          </div>

          <Field
            id="pay-remark"
            label="备注"
            value={remark}
            onChange={setRemark}
            placeholder="可选"
          />

          {fxPreview && (
            <div className="bg-b2-paper flex flex-wrap items-center justify-between gap-2 rounded-lg border px-3 py-2 text-xs">
              <span>
                账面折算本位币：
                <strong className="font-mono">{fxPreview.bookAmountBase.toFixed(4)}</strong>
              </span>
              <span>
                实付折算本位币：
                <strong className="font-mono">{fxPreview.paidAmountBase.toFixed(4)}</strong>
              </span>
              <span
                className={
                  fxPreview.fxGainLossBase > 0
                    ? "text-emerald-600"
                    : fxPreview.fxGainLossBase < 0
                      ? "text-destructive"
                      : "text-muted-foreground"
                }
              >
                汇兑损益：
                <strong className="font-mono">
                  {fxPreview.fxGainLossBase > 0 ? "+" : ""}
                  {fxPreview.fxGainLossBase.toFixed(4)}
                </strong>
                {fxPreview.fxGainLossBase > 0
                  ? "（收益）"
                  : fxPreview.fxGainLossBase < 0
                    ? "（损失）"
                    : ""}
              </span>
            </div>
          )}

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
              {submitting ? "提交中…" : "确认登记"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
