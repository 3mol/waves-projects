import { PermissionGate } from "@/components/auth/permission-gate"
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
import { Label } from "@/components/ui/label"
import {
  ActionButton,
  B2Badge,
  B2Table,
  ConfirmActionButton,
  SectionTitle,
  auditTimeColumn,
} from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import {
  cancelPurchasePriceAdjustment,
  createPurchaseCostCharge,
  createPurchasePriceAdjustment,
  postPurchaseCostCharge,
  postPurchasePriceAdjustment,
  previewPurchaseCostCharge,
  reversePurchaseCostCharge,
} from "@/lib/api/purchase"
import { usePurchaseCostCharges, usePurchasePriceAdjustments } from "@/lib/queries/use-purchase"
import {
  type CostAllocationMethod,
  CostAllocationMethodLabels,
  type PurchaseCostChargeAllocationPreviewResponse,
  type PurchaseCostChargeResponse,
  PurchaseCostChargeStatusLabels,
  type PurchaseOrderResponse,
  type PurchasePriceAdjustmentResponse,
  PurchasePriceAdjustmentStatusLabels,
} from "@/lib/schemas/purchase"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

const ADJUSTMENT_TYPE_LABELS: Record<string, string> = {
  RED_REVERSAL: "红冲",
  BLUE_DEDUCTION: "蓝减",
  BLUE_SUPPLEMENT: "蓝补",
  MANUAL_REVALUATION: "人工重估",
}

function nowStamp(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, "0")
  return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`
}

export function PurchaseCostPanels({ order }: { order: PurchaseOrderResponse }) {
  const queryClient = useQueryClient()
  const chargesQuery = usePurchaseCostCharges(order.purchaseOrderCode)
  const adjustmentsQuery = usePurchasePriceAdjustments(order.purchaseOrderCode)

  const [pendingKey, setPendingKey] = useState<string | null>(null)
  const [chargeOpen, setChargeOpen] = useState(false)
  const [adjustOpen, setAdjustOpen] = useState(false)
  const [reverseTarget, setReverseTarget] = useState<PurchaseCostChargeResponse | null>(null)
  const [reverseReason, setReverseReason] = useState("费用录入有误，发起红冲")

  async function refresh() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
      queryClient.invalidateQueries({
        queryKey: ["purchase-cost-charges", order.purchaseOrderCode],
      }),
      queryClient.invalidateQueries({
        queryKey: ["purchase-price-adjustments", order.purchaseOrderCode],
      }),
    ])
  }

  async function runAction(key: string, label: string, fn: () => Promise<unknown>) {
    setPendingKey(key)
    try {
      await fn()
      toast.success(`已${label}`)
      await refresh()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPendingKey(null)
    }
  }

  const charges = chargesQuery.data ?? []
  const adjustments = adjustmentsQuery.data ?? []

  return (
    <div className="space-y-5">
      {/* 附加费用分摊 */}
      <div className="space-y-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <SectionTitle note={`${charges.length} 笔`}>附加费用分摊</SectionTitle>
          <PermissionGate permission="purchase:cost:write">
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              onClick={() => setChargeOpen(true)}
            >
              新增附加费用
            </Button>
          </PermissionGate>
        </div>
        <B2Table<PurchaseCostChargeResponse>
          columns={[
            {
              key: "chargeCode",
              header: "费用单号",
              cell: (c) => <span className="font-mono text-xs">{c.chargeCode}</span>,
            },
            {
              key: "costItemType",
              header: "费用科目",
              cell: (c) => c.costItemType,
            },
            {
              key: "allocationMethod",
              header: "分摊方式",
              cell: (c) => CostAllocationMethodLabels[c.allocationMethod] ?? c.allocationMethod,
            },
            {
              key: "counterparty",
              header: "对手方",
              cell: (c) => <span className="font-mono text-xs">{c.counterpartyCode}</span>,
            },
            {
              key: "amount",
              header: "原币金额",
              className: "text-right",
              cell: (c) => (
                <span className="font-mono text-xs">
                  {c.currencyCode} {formatMoney(c.amount)}
                </span>
              ),
            },
            {
              key: "amountBase",
              header: "本位币金额",
              className: "text-right",
              cell: (c) => <span className="font-mono">{formatMoney(c.amountBase)}</span>,
            },
            {
              key: "capitalizable",
              header: "资本化",
              cell: (c) => (c.capitalizable ? "入存货成本" : "费用化"),
            },
            {
              key: "status",
              header: "状态",
              cell: (c) => <B2Badge status={c.status} labels={PurchaseCostChargeStatusLabels} />,
            },
            {
              key: "postedAt",
              header: "过账时间",
              cell: (c) => (
                <span className="whitespace-nowrap font-mono text-xs">
                  {formatDateTime(c.postedAt) || "—"}
                </span>
              ),
            },
            auditTimeColumn(),
            {
              key: "actions",
              header: "操作",
              className: "text-right",
              cell: (c) => (
                <PermissionGate permission="purchase:cost:write">
                  <div className="flex justify-end gap-1">
                    {c.status === "DRAFT" && (
                      <ActionButton
                        label="过账"
                        pending={pendingKey === `post-${c.chargeCode}`}
                        disabled={pendingKey !== null}
                        onClick={() =>
                          runAction(`post-${c.chargeCode}`, "过账附加费用", () =>
                            postPurchaseCostCharge(c.chargeCode),
                          )
                        }
                      />
                    )}
                    {c.status === "POSTED" && (
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={pendingKey !== null}
                        onClick={() => {
                          setReverseReason("费用录入有误，发起红冲")
                          setReverseTarget(c)
                        }}
                      >
                        红冲
                      </Button>
                    )}
                  </div>
                </PermissionGate>
              ),
            },
          ]}
          data={charges}
          loading={chargesQuery.isLoading}
          error={chargesQuery.error as Error | null}
          rowKey={(c) => c.chargeCode}
          emptyText="暂无附加费用分摊记录"
        />
      </div>

      {/* 采购价差调账 */}
      <div className="space-y-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <SectionTitle note={`${adjustments.length} 笔`}>采购价差调账</SectionTitle>
          <PermissionGate permission="purchase:cost:write">
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              onClick={() => setAdjustOpen(true)}
            >
              新增价差调账
            </Button>
          </PermissionGate>
        </div>
        <B2Table<PurchasePriceAdjustmentResponse>
          columns={[
            {
              key: "adjustmentCode",
              header: "调账单号",
              cell: (a) => <span className="font-mono text-xs">{a.adjustmentCode}</span>,
            },
            {
              key: "receiveOrderCode",
              header: "收货单号",
              cell: (a) => <span className="font-mono text-xs">{a.receiveOrderCode}</span>,
            },
            {
              key: "adjustmentType",
              header: "调整类型",
              cell: (a) => ADJUSTMENT_TYPE_LABELS[a.adjustmentType] ?? a.adjustmentType,
            },
            {
              key: "snapshotMode",
              header: "快照模式",
              cell: (a) => (
                <span className="text-xs">
                  {a.snapshotMode === "RETROACTIVE_REPLAY" ? "事件重放" : "当期重算"}
                </span>
              ),
            },
            {
              key: "totalDeltaCostBase",
              header: "本位币价差",
              className: "text-right",
              cell: (a) => {
                const v = Number(a.totalDeltaCostBase)
                return (
                  <span
                    className={`font-mono ${v < 0 ? "text-emerald-600" : v > 0 ? "text-amber-700" : ""}`}
                  >
                    {v > 0 ? "+" : ""}
                    {formatMoney(v)}
                  </span>
                )
              },
            },
            {
              key: "reasonCode",
              header: "原因",
              cell: (a) => (
                <span className="text-xs">
                  {a.reasonCode}：{a.reasonDetail}
                </span>
              ),
            },
            {
              key: "status",
              header: "状态",
              cell: (a) => (
                <B2Badge status={a.status} labels={PurchasePriceAdjustmentStatusLabels} />
              ),
            },
            auditTimeColumn(),
            {
              key: "actions",
              header: "操作",
              className: "text-right",
              cell: (a) => (
                <PermissionGate permission="purchase:cost:write">
                  {a.status === "DRAFT" && (
                    <div className="flex justify-end gap-1">
                      <ActionButton
                        label="过账"
                        pending={pendingKey === `adj-post-${a.adjustmentCode}`}
                        disabled={pendingKey !== null}
                        onClick={() =>
                          runAction(`adj-post-${a.adjustmentCode}`, "过账价差调账", () =>
                            postPurchasePriceAdjustment(a.adjustmentCode),
                          )
                        }
                      />
                      <ConfirmActionButton
                        label="取消"
                        pending={pendingKey === `adj-cancel-${a.adjustmentCode}`}
                        disabled={pendingKey !== null}
                        confirmTitle={`确认取消调账单 ${a.adjustmentCode}？`}
                        confirmDescription="取消后该草稿将不再允许过账。"
                        onConfirm={() =>
                          runAction(`adj-cancel-${a.adjustmentCode}`, "取消调账单", () =>
                            cancelPurchasePriceAdjustment(a.adjustmentCode),
                          )
                        }
                      />
                    </div>
                  )}
                </PermissionGate>
              ),
            },
          ]}
          data={adjustments}
          loading={adjustmentsQuery.isLoading}
          error={adjustmentsQuery.error as Error | null}
          rowKey={(a) => a.adjustmentCode}
          emptyText="暂无采购价差调账记录"
        />
      </div>

      {/* 红冲费用确认弹窗 */}
      <Dialog open={reverseTarget !== null} onOpenChange={(o) => !o && setReverseTarget(null)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>红冲附加费用 {reverseTarget?.chargeCode}</DialogTitle>
            <DialogDescription>红冲后将生成冲销记录并释放对应分摊成本。</DialogDescription>
          </DialogHeader>
          <div className="space-y-1">
            <Label htmlFor="rev-reason">红冲原因 *</Label>
            <Input
              id="rev-reason"
              value={reverseReason}
              onChange={(e) => setReverseReason(e.target.value)}
            />
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setReverseTarget(null)}>
              取消
            </Button>
            <Button
              variant="destructive"
              disabled={!reverseReason.trim() || pendingKey !== null}
              onClick={async () => {
                if (!reverseTarget) return
                const targetCode = reverseTarget.chargeCode
                await runAction(`rev-${targetCode}`, "红冲附加费用", () =>
                  reversePurchaseCostCharge(targetCode, { reason: reverseReason.trim() }),
                )
                setReverseTarget(null)
              }}
            >
              确认红冲
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <ChargeCreateDialog
        open={chargeOpen}
        onOpenChange={setChargeOpen}
        order={order}
        onCreated={refresh}
      />
      <PriceAdjustmentCreateDialog
        open={adjustOpen}
        onOpenChange={setAdjustOpen}
        order={order}
        onCreated={refresh}
      />
    </div>
  )
}

function ChargeCreateDialog({
  open,
  onOpenChange,
  order,
  onCreated,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  order: PurchaseOrderResponse
  onCreated: () => Promise<void>
}) {
  const [chargeCode, setChargeCode] = useState("")
  const [costItemType, setCostItemType] = useState("FREIGHT")
  const [allocationMethod, setAllocationMethod] = useState<CostAllocationMethod>("BY_AMOUNT")
  const [currencyCode, setCurrencyCode] = useState(order.currencyCode ?? "CNY")
  const [amount, setAmount] = useState("")
  const [counterpartyType, setCounterpartyType] = useState<"SUPPLIER" | "LOGISTICS">("LOGISTICS")
  const [counterpartyCode, setCounterpartyCode] = useState(order.supplierCode)
  const [capitalizable, setCapitalizable] = useState(true)
  const [generateSettlement, setGenerateSettlement] = useState(true)
  const [reason, setReason] = useState("")
  const [preview, setPreview] = useState<PurchaseCostChargeAllocationPreviewResponse | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setChargeCode(`PCC-${nowStamp()}`)
    setCostItemType("FREIGHT")
    setAllocationMethod("BY_AMOUNT")
    setCurrencyCode(order.currencyCode ?? "CNY")
    setAmount("")
    setCounterpartyType("SUPPLIER")
    setCounterpartyCode(order.supplierCode)
    setCapitalizable(true)
    setGenerateSettlement(true)
    setReason("")
    setPreview(null)
    setError(null)
  }, [open, order])

  async function handlePreview() {
    const numAmt = Number(amount)
    if (!Number.isFinite(numAmt) || numAmt <= 0) {
      setError("请输入大于 0 的费用金额")
      return
    }
    setError(null)
    try {
      const res = await previewPurchaseCostCharge({
        purchaseOrderCode: order.purchaseOrderCode,
        allocationMethod,
        amount: numAmt,
        currencyCode: currencyCode.trim().toUpperCase() || undefined,
      })
      setPreview(res)
    } catch (e) {
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const numAmt = Number(amount)
    if (!Number.isFinite(numAmt) || numAmt <= 0) {
      setError("请输入大于 0 的费用金额")
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await createPurchaseCostCharge({
        chargeCode: chargeCode.trim(),
        purchaseOrderCode: order.purchaseOrderCode,
        costItemType: costItemType.trim(),
        allocationMethod,
        capitalizable,
        currencyCode: currencyCode.trim().toUpperCase() || undefined,
        amount: numAmt,
        counterpartyType,
        counterpartyCode: counterpartyCode.trim(),
        generateSettlement,
        reason: reason.trim() || null,
      })
      toast.success("附加费用草稿已创建")
      await onCreated()
      onOpenChange(false)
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
          <DialogTitle>新增采购附加费用</DialogTitle>
          <DialogDescription>可先试算按金额/数量的分摊明细，保存草稿后再过账。</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="pcc-code">费用单号 *</Label>
              <Input
                id="pcc-code"
                value={chargeCode}
                onChange={(e) => setChargeCode(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="pcc-type">费用科目 *</Label>
              <Input
                id="pcc-type"
                value={costItemType}
                onChange={(e) => setCostItemType(e.target.value)}
                placeholder="FREIGHT / DUTY / INSURANCE"
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-3 gap-3">
            <div className="space-y-1">
              <Label htmlFor="pcc-method">分摊方式</Label>
              <select
                id="pcc-method"
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={allocationMethod}
                onChange={(e) => setAllocationMethod(e.target.value as CostAllocationMethod)}
              >
                <option value="BY_AMOUNT">按未税货款</option>
                <option value="BY_QUANTITY">按数量</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="pcc-cur">币种</Label>
              <Input
                id="pcc-cur"
                className="font-mono uppercase"
                value={currencyCode}
                onChange={(e) => setCurrencyCode(e.target.value)}
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="pcc-amt">金额 *</Label>
              <Input
                id="pcc-amt"
                type="number"
                step="0.01"
                min="0.01"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="pcc-cp-type">对手方类型</Label>
              <select
                id="pcc-cp-type"
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={counterpartyType}
                onChange={(e) => setCounterpartyType(e.target.value as "SUPPLIER" | "LOGISTICS")}
              >
                <option value="SUPPLIER">供应商</option>
                <option value="LOGISTICS">物流商</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="pcc-cp-code">对手方编码 *</Label>
              <Input
                id="pcc-cp-code"
                value={counterpartyCode}
                onChange={(e) => setCounterpartyCode(e.target.value)}
                required
              />
            </div>
          </div>
          <div className="flex flex-wrap gap-4 text-sm">
            <label className="flex items-center gap-1.5">
              <input
                type="checkbox"
                checked={capitalizable}
                onChange={(e) => setCapitalizable(e.target.checked)}
              />
              资本化计入存货成本
            </label>
            <label className="flex items-center gap-1.5">
              <input
                type="checkbox"
                checked={generateSettlement}
                onChange={(e) => setGenerateSettlement(e.target.checked)}
              />
              过账时生成结算明细
            </label>
          </div>
          <div className="space-y-1">
            <Label htmlFor="pcc-reason">备注/原因</Label>
            <Input id="pcc-reason" value={reason} onChange={(e) => setReason(e.target.value)} />
          </div>

          {preview && (
            <div className="bg-b2-paper space-y-1.5 rounded-md border p-3 text-xs">
              <div className="font-medium">
                分摊预览（本位币合计 {formatMoney(preview.amountBase)}）
              </div>
              {preview.allocations.map((al) => (
                <div key={al.skuCode} className="flex justify-between font-mono">
                  <span>{al.skuCode}</span>
                  <span>{formatMoney(al.allocatedAmountBase)}</span>
                </div>
              ))}
            </div>
          )}

          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={handlePreview}>
              分摊试算
            </Button>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存草稿"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function PriceAdjustmentCreateDialog({
  open,
  onOpenChange,
  order,
  onCreated,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  order: PurchaseOrderResponse
  onCreated: () => Promise<void>
}) {
  const [adjustmentCode, setAdjustmentCode] = useState("")
  const [receiveOrderCode, setReceiveOrderCode] = useState("")
  const [adjustmentType, setAdjustmentType] = useState<
    "RED_REVERSAL" | "BLUE_DEDUCTION" | "BLUE_SUPPLEMENT"
  >("BLUE_DEDUCTION")
  const [snapshotMode, setSnapshotMode] = useState<"PROSPECTIVE_CURRENT" | "RETROACTIVE_REPLAY">(
    "PROSPECTIVE_CURRENT",
  )
  const [skuCode, setSkuCode] = useState(order.items[0]?.skuCode ?? "")
  const [deltaAmount, setDeltaAmount] = useState("")
  const [reasonCode, setReasonCode] = useState("SUPPLIER_REBATE")
  const [reasonDetail, setReasonDetail] = useState("")
  const [adjustSettlement, setAdjustSettlement] = useState(true)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setAdjustmentCode(`PPA-${nowStamp()}`)
    setReceiveOrderCode("")
    setAdjustmentType("BLUE_DEDUCTION")
    setSnapshotMode("PROSPECTIVE_CURRENT")
    setSkuCode(order.items[0]?.skuCode ?? "")
    setDeltaAmount("")
    setReasonCode("SUPPLIER_REBATE")
    setReasonDetail("")
    setAdjustSettlement(true)
    setError(null)
  }, [open, order])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const numDelta = Number(deltaAmount)
    if (!Number.isFinite(numDelta) || numDelta === 0) {
      setError("价差金额不能为 0")
      return
    }
    const rate = Number(order.exchangeRate ?? 1)
    setSubmitting(true)
    setError(null)
    try {
      await createPurchasePriceAdjustment({
        adjustmentCode: adjustmentCode.trim(),
        receiveOrderCode: receiveOrderCode.trim(),
        adjustmentType,
        snapshotMode,
        adjustSettlement,
        reasonCode: reasonCode.trim(),
        reasonDetail: reasonDetail.trim() || "采购价差调账",
        items: [
          {
            skuCode: skuCode.trim(),
            deltaAmount: numDelta,
            deltaCostBase: Math.round(numDelta * rate * 10000) / 10000,
          },
        ],
      })
      toast.success("价差调账草稿已创建")
      await onCreated()
      onOpenChange(false)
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
          <DialogTitle>新增采购价差调账</DialogTitle>
          <DialogDescription>过账后将异步联动库存成本台账与往来结算差额。</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="ppa-code">调账单号 *</Label>
              <Input
                id="ppa-code"
                value={adjustmentCode}
                onChange={(e) => setAdjustmentCode(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="ppa-ro">关联收货单号 *</Label>
              <Input
                id="ppa-ro"
                value={receiveOrderCode}
                onChange={(e) => setReceiveOrderCode(e.target.value)}
                placeholder="如 RO-..."
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="ppa-type">调账类型</Label>
              <select
                id="ppa-type"
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={adjustmentType}
                onChange={(e) =>
                  setAdjustmentType(
                    e.target.value as "RED_REVERSAL" | "BLUE_DEDUCTION" | "BLUE_SUPPLEMENT",
                  )
                }
              >
                <option value="BLUE_DEDUCTION">蓝减（降价/返利）</option>
                <option value="BLUE_SUPPLEMENT">蓝补（补价）</option>
                <option value="RED_REVERSAL">红冲</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="ppa-mode">快照模式</Label>
              <select
                id="ppa-mode"
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={snapshotMode}
                onChange={(e) =>
                  setSnapshotMode(e.target.value as "PROSPECTIVE_CURRENT" | "RETROACTIVE_REPLAY")
                }
              >
                <option value="PROSPECTIVE_CURRENT">当期即时重算</option>
                <option value="RETROACTIVE_REPLAY">未关账期事件重放</option>
              </select>
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="ppa-sku">SKU *</Label>
              <select
                id="ppa-sku"
                className="h-9 w-full rounded-md border bg-background px-2 text-sm font-mono"
                value={skuCode}
                onChange={(e) => setSkuCode(e.target.value)}
                required
              >
                {order.items.map((it) => (
                  <option key={it.skuCode} value={it.skuCode}>
                    {it.skuCode}
                  </option>
                ))}
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="ppa-delta">价差原币金额 *</Label>
              <Input
                id="ppa-delta"
                type="number"
                step="0.01"
                value={deltaAmount}
                onChange={(e) => setDeltaAmount(e.target.value)}
                placeholder="负数为降价，正数为补价"
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="ppa-rcode">原因码 *</Label>
              <Input
                id="ppa-rcode"
                value={reasonCode}
                onChange={(e) => setReasonCode(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="ppa-rdetail">原因说明 *</Label>
              <Input
                id="ppa-rdetail"
                value={reasonDetail}
                onChange={(e) => setReasonDetail(e.target.value)}
                required
              />
            </div>
          </div>
          <label className="flex items-center gap-1.5 text-sm">
            <input
              type="checkbox"
              checked={adjustSettlement}
              onChange={(e) => setAdjustSettlement(e.target.checked)}
            />
            联动生成结算差额明细
          </label>
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存草稿"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
