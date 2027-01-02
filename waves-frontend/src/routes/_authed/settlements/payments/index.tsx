import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { PaymentDialog } from "@/features/settlements/payment-dialog"
import { usePaymentList } from "@/lib/queries/use-settlement"
import { PaymentChannelLabels, PaymentDirectionLabels } from "@/lib/schemas/common"
import type { Payment } from "@/lib/schemas/settlement"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/settlements/payments/")({
  component: PaymentListPage,
})

function PaymentListPage() {
  const { content, pagination, isLoading, error } = usePaymentList()
  const [createOpen, setCreateOpen] = useState(false)

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="付款记录"
        actions={
          <PermissionGate permission="settlement:payment:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              登记收付款
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<Payment>
        columns={[
          {
            key: "paymentCode",
            header: "收付款单号",
            cell: (p) => <span className="font-mono text-xs">{p.paymentCode}</span>,
          },
          {
            key: "settlementOrderCode",
            header: "所属结算单",
            cell: (p) => <DocRef type="settlement-order" code={p.settlementOrderCode} />,
          },
          {
            key: "direction",
            header: "方向",
            cell: (p) => <B2Badge status={p.direction} labels={PaymentDirectionLabels} />,
          },
          {
            key: "amount",
            header: "金额",
            className: "text-right",
            cell: (p) => <span className="font-mono">{formatMoney(p.amount)}</span>,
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
            key: "paidAt",
            header: "付款时间",
            cell: (p) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(p.paidAt)}
              </span>
            ),
          },
          auditTimeColumn(),
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(p) => p.paymentCode}
        emptyText="暂无收付款记录"
      />

      <PaymentDialog open={createOpen} onOpenChange={setCreateOpen} />
    </div>
  )
}
