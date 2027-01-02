import { Button } from "@/components/ui/button"
import {
  ActionButton,
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
  B2Table,
  ConfirmActionButton,
  InfoCard,
  SectionTitle,
} from "@/features/common/b2"
import { DocRef, resolveSourceDocType } from "@/features/common/doc-ref"
import { PaymentDialog } from "@/features/settlements/payment-dialog"
import { ApiError } from "@/lib/api/client"
import {
  cancelSettlementOrder,
  closeSettlementOrder,
  confirmSettlementOrder,
  reconcileSettlementOrder,
} from "@/lib/api/settlement"
import { useSettlementOrder } from "@/lib/queries/use-settlement"
import {
  CounterpartyTypeLabels,
  PaymentChannelLabels,
  PaymentDirectionLabels,
  SettlementDirectionLabels,
  SettlementOrderStatusLabels,
  SettlementSourceTypeLabels,
} from "@/lib/schemas/common"
import type { Payment, SettlementItem } from "@/lib/schemas/settlement"
import { formatDate, formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/settlements/settlement-orders/$code")({
  component: SettlementOrderDetailPage,
})

function SettlementOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useSettlementOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [payOpen, setPayOpen] = useState(false)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["settlement-order"] }),
        queryClient.invalidateQueries({ queryKey: ["settlement-item"] }),
        queryClient.invalidateQueries({ queryKey: ["payment"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={8} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const remaining = Math.max(0, Number(data.totalAmount) - Number(data.paidAmount))
  const canPay = (data.status === "RECONCILED" || data.status === "PARTIALLY_PAID") && remaining > 0
  const canCancel =
    (data.status === "DRAFT" || data.status === "CONFIRMED") && data.payments.length === 0

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/settlements/settlement-orders" domainLabel="结算单" code={code} />

      <B2DetailHeader
        code={data.settlementOrderCode}
        badge={<B2Badge status={data.status} labels={SettlementOrderStatusLabels} />}
        subtitle={`${CounterpartyTypeLabels[data.counterpartyType] ?? data.counterpartyType}：${data.counterpartyName || data.counterpartyCode}`}
        actions={
          <>
            {data.status === "DRAFT" && (
              <ActionButton
                label="确认"
                pending={pending === "确认"}
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmSettlementOrder(code))}
              />
            )}
            {data.status === "CONFIRMED" && (
              <ActionButton
                label="对账"
                pending={pending === "对账"}
                disabled={pending !== null}
                onClick={() => run("对账", () => reconcileSettlementOrder(code))}
              />
            )}
            {canPay && (
              <Button
                size="sm"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setPayOpen(true)}
              >
                {data.direction === "RECEIVABLE" ? "登记收款" : "登记付款"}
              </Button>
            )}
            {data.status === "PAID" && (
              <ActionButton
                label="关闭"
                pending={pending === "关闭"}
                disabled={pending !== null}
                onClick={() => run("关闭", () => closeSettlementOrder(code))}
              />
            )}
            {canCancel && (
              <ConfirmActionButton
                label="作废"
                pending={pending === "作废"}
                disabled={pending !== null}
                confirmTitle={`确认作废结算单 ${data.settlementOrderCode}？`}
                confirmDescription="作废后已关联的结算明细将释放回未出账状态，可被新结算单重新吸纳。"
                onConfirm={() => run("作废", () => cancelSettlementOrder(code))}
              />
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="收付方向">
          <B2Badge status={data.direction} labels={SettlementDirectionLabels} />
        </InfoCard>
        <InfoCard label="对手方编码">{data.counterpartyCode}</InfoCard>
        <InfoCard label="币种 / 汇率">
          <span className="font-mono text-xs">
            {data.currencyCode ?? "CNY"} · {data.exchangeRate ?? 1}
          </span>
        </InfoCard>
        <InfoCard label="账期">
          {formatDate(data.periodStart)} ~ {formatDate(data.periodEnd)}
        </InfoCard>
        <InfoCard label="到期日">{data.dueDate ? formatDate(data.dueDate) : "—"}</InfoCard>
        <InfoCard label="原币总金额">{formatMoney(data.totalAmount)}</InfoCard>
        <InfoCard label="本位币总额">
          {formatMoney(data.totalAmountBase ?? data.totalAmount)}
        </InfoCard>
        <InfoCard label="已结 / 未结">
          <span className="font-mono text-xs">
            {formatMoney(data.paidAmount)} / {formatMoney(remaining)}
          </span>
        </InfoCard>
        <InfoCard label="累计汇兑损益">
          {(() => {
            const fx = Number(data.fxGainLossBase ?? 0)
            return (
              <span
                className={`font-mono ${fx > 0 ? "text-emerald-600" : fx < 0 ? "text-destructive" : ""}`}
              >
                {fx > 0 ? "+" : ""}
                {formatMoney(fx)}
              </span>
            )
          })()}
        </InfoCard>
        <InfoCard label="确认时间">{formatDateTime(data.confirmedAt) || "—"}</InfoCard>
        <InfoCard label="对账 / 关闭时间">
          {formatDateTime(data.closedAt) || formatDateTime(data.reconciledAt) || "—"}
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      {data.remark && (
        <div className="bg-b2-paper text-muted-foreground rounded-lg border px-4 py-2.5 text-sm">
          备注：<span className="text-foreground">{data.remark}</span>
        </div>
      )}

      <SectionTitle note={`${data.items.length} 项`}>结算明细</SectionTitle>
      <B2Table<SettlementItem>
        columns={[
          {
            key: "itemCode",
            header: "明细号",
            cell: (it) => <span className="font-mono text-xs">{it.itemCode}</span>,
          },
          {
            key: "sourceType",
            header: "来源类型",
            cell: (it) => SettlementSourceTypeLabels[it.sourceType] ?? it.sourceType,
          },
          {
            key: "sourceCode",
            header: "来源单号",
            cell: (it) => (
              <DocRef
                type={resolveSourceDocType(it.sourceType, it.sourceCode)}
                code={it.sourceCode}
              />
            ),
          },
          {
            key: "quantity",
            header: "数量",
            className: "text-right",
            cell: (it) => (
              <span className="font-mono">{it.quantity != null ? it.quantity : "—"}</span>
            ),
          },
          {
            key: "unitPrice",
            header: "单价",
            className: "text-right",
            cell: (it) => (
              <span className="font-mono">
                {it.unitPrice != null ? formatMoney(it.unitPrice) : "—"}
              </span>
            ),
          },
          {
            key: "amount",
            header: "金额",
            className: "text-right",
            cell: (it) => <span className="font-mono">{formatMoney(it.amount)}</span>,
          },
        ]}
        data={data.items}
        rowKey={(it) => it.itemCode}
        emptyText="暂无明细"
      />

      <SectionTitle note={`${data.payments.length} 笔`}>收付款记录</SectionTitle>
      <B2Table<Payment>
        columns={[
          {
            key: "paymentCode",
            header: "收付款单号",
            cell: (p) => <span className="font-mono text-xs">{p.paymentCode}</span>,
          },
          {
            key: "direction",
            header: "方向",
            cell: (p) => <B2Badge status={p.direction} labels={PaymentDirectionLabels} />,
          },
          {
            key: "channel",
            header: "支付渠道",
            cell: (p) => PaymentChannelLabels[p.channel] ?? p.channel,
          },
          {
            key: "voucherNo",
            header: "凭证号",
            cell: (p) => <span className="font-mono text-xs">{p.voucherNo || "—"}</span>,
          },
          {
            key: "amount",
            header: "原币金额",
            className: "text-right",
            cell: (p) => <span className="font-mono">{formatMoney(p.amount)}</span>,
          },
          {
            key: "exchangeRate",
            header: "实付汇率",
            className: "text-right",
            cell: (p) => <span className="font-mono text-xs">{p.exchangeRate ?? "—"}</span>,
          },
          {
            key: "fxGainLossBase",
            header: "汇兑损益",
            className: "text-right",
            cell: (p) => {
              const fx = Number(p.fxGainLossBase ?? 0)
              return (
                <span
                  className={`font-mono text-xs ${fx > 0 ? "text-emerald-600" : fx < 0 ? "text-destructive" : "text-muted-foreground"}`}
                >
                  {fx === 0 ? "—" : `${fx > 0 ? "+" : ""}${formatMoney(fx)}`}
                </span>
              )
            },
          },
          {
            key: "paidAt",
            header: "付款时间",
            cell: (p) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(p.paidAt)}
              </span>
            ),
          },
        ]}
        data={data.payments}
        rowKey={(p) => p.paymentCode}
        emptyText="暂无收付款记录"
      />

      <PaymentDialog open={payOpen} onOpenChange={setPayOpen} defaultOrder={data} />
    </div>
  )
}
