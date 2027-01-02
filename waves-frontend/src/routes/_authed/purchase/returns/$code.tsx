import {
  ActionButton,
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
  B2Table,
  InfoCard,
  SectionTitle,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import { confirmPurchaseReturn, submitPurchaseReturn } from "@/lib/api/purchase"
import { usePurchaseReturn } from "@/lib/queries/use-purchase"
import { PurchaseReturnStatusLabels } from "@/lib/schemas/common"
import type { ReturnItemResponse } from "@/lib/schemas/purchase"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/returns/$code")({
  component: PurchaseReturnDetailPage,
})

function PurchaseReturnDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePurchaseReturn(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)

  async function run(action: string, fn: () => Promise<unknown>, confirmed = false) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["purchase-return"] }),
        ...(confirmed
          ? [
              queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
              queryClient.invalidateQueries({ queryKey: ["inventory"] }),
              queryClient.invalidateQueries({ queryKey: ["settlement-item"] }),
            ]
          : []),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const totalAmount = data.items.reduce((sum, it) => sum + Number(it.unitPrice) * it.quantity, 0)
  const hasReturnedOutbound = data.status === "RETURNED" && Boolean(data.purchaseOrderCode)

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/purchase/returns" domainLabel="采购退货" code={code} />

      <B2DetailHeader
        code={data.returnCode}
        badge={<B2Badge status={data.status} labels={PurchaseReturnStatusLabels} />}
        subtitle={`供应商：${data.supplierCode}`}
        actions={
          <>
            {data.status === "DRAFT" && (
              <ActionButton
                label="提交"
                pending={pending === "提交"}
                onClick={() => run("提交", () => submitPurchaseReturn(code))}
              />
            )}
            {data.status === "SUBMITTED" && (
              <ActionButton
                label="确认退货"
                pending={pending === "确认退货"}
                onClick={() => run("确认退货", () => confirmPurchaseReturn(code), true)}
              />
            )}
          </>
        }
      />

      <div
        className={`grid grid-cols-2 gap-3 ${hasReturnedOutbound ? "md:grid-cols-5" : "md:grid-cols-4"}`}
      >
        <InfoCard label="供应商编码">{data.supplierCode}</InfoCard>
        <InfoCard label="关联采购单">
          <DocRef type="purchase-order" code={data.purchaseOrderCode} />
        </InfoCard>
        <InfoCard label="退货总额">{formatMoney(totalAmount)}</InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={PurchaseReturnStatusLabels} />
        </InfoCard>
        {hasReturnedOutbound && (
          <InfoCard label="退货出库单">
            <DocRef type="outbound-order" code={`OB-PR-${data.returnCode}`} />
          </InfoCard>
        )}
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>退货明细</SectionTitle>
      <B2Table<ReturnItemResponse>
        columns={[
          {
            key: "skuCode",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "退货数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
          {
            key: "unitPrice",
            header: "退货单价",
            className: "text-right",
            cell: (it) => <span className="font-mono">{formatMoney(it.unitPrice)}</span>,
          },
          {
            key: "subtotal",
            header: "小计",
            className: "text-right",
            cell: (it) => (
              <span className="font-mono">{formatMoney(Number(it.unitPrice) * it.quantity)}</span>
            ),
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无明细"
      />
    </div>
  )
}
