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
import { DocRef } from "@/features/common/doc-ref"
import { PurchaseCostPanels } from "@/features/purchase/purchase-cost-panels"
import { PurchaseOrderDialog } from "@/features/purchase/purchase-order-dialog"
import { PurchaseReturnDialog } from "@/features/purchase/purchase-return-dialog"
import { ReceiveOrderDialog } from "@/features/purchase/receive-order-dialog"
import { ApiError } from "@/lib/api/client"
import {
  cancelPurchaseOrder,
  confirmPurchaseOrder,
  shipPurchaseOrder,
  submitPurchaseOrder,
} from "@/lib/api/purchase"
import { usePurchaseOrder } from "@/lib/queries/use-purchase"
import { PurchaseOrderStatusLabels } from "@/lib/schemas/common"
import type { PurchaseOrderItem } from "@/lib/schemas/purchase"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/purchase-orders/$code")({
  component: PurchaseOrderDetailPage,
})

function PurchaseOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePurchaseOrder(code)
  const queryClient = useQueryClient()

  const [pending, setPending] = useState<string | null>(null)
  const [editOpen, setEditOpen] = useState(false)
  const [receiveOpen, setReceiveOpen] = useState(false)
  const [returnOpen, setReturnOpen] = useState(false)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-analysis"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const canReceive = data.status === "SHIPPED" || data.status === "PARTIAL_RECEIVED"
  const canReturn = data.status === "PARTIAL_RECEIVED" || data.status === "FULLY_RECEIVED"

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/purchase/purchase-orders" domainLabel="采购单" code={code} />

      <B2DetailHeader
        code={data.purchaseOrderCode}
        badge={<B2Badge status={data.status} labels={PurchaseOrderStatusLabels} />}
        subtitle={`供应商：${data.supplierCode}`}
        actions={
          <>
            {data.status === "DRAFT" && (
              <>
                <Button
                  size="sm"
                  variant="outline"
                  className="rounded-lg"
                  disabled={pending !== null}
                  onClick={() => setEditOpen(true)}
                >
                  编辑
                </Button>
                <ActionButton
                  label="提交"
                  pending={pending === "提交"}
                  disabled={pending !== null}
                  onClick={() => run("提交", () => submitPurchaseOrder(code))}
                />
              </>
            )}
            {data.status === "SUBMITTED" && (
              <ActionButton
                label="确认"
                pending={pending === "确认"}
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmPurchaseOrder(code))}
              />
            )}
            {data.status === "CONFIRMED" && (
              <ActionButton
                label="发运"
                pending={pending === "发运"}
                disabled={pending !== null}
                onClick={() => run("发运", () => shipPurchaseOrder(code))}
              />
            )}
            {(data.status === "DRAFT" || data.status === "SUBMITTED") && (
              <ConfirmActionButton
                label="作废"
                pending={pending === "作废"}
                disabled={pending !== null}
                confirmTitle={`确认作废采购单 ${data.purchaseOrderCode}？`}
                confirmDescription="作废后采购单将进入已取消状态且不可恢复。"
                onConfirm={() => run("作废", () => cancelPurchaseOrder(code))}
              />
            )}
            {canReceive && (
              <Button
                size="sm"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setReceiveOpen(true)}
              >
                创建收货单
              </Button>
            )}
            {canReturn && (
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setReturnOpen(true)}
              >
                发起退货
              </Button>
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="供应商编码">{data.supplierCode}</InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={PurchaseOrderStatusLabels} />
        </InfoCard>
        <InfoCard label="原币总金额">
          {data.currencyCode && data.currencyCode !== "CNY" ? `${data.currencyCode} ` : ""}
          {formatMoney(data.totalAmount)}
        </InfoCard>
        <InfoCard label="币种 / 汇率">
          <span className="font-mono text-xs">
            {data.currencyCode ?? "CNY"} · {data.exchangeRate ?? 1}
          </span>
        </InfoCard>
        <InfoCard label="未税货款">
          {data.goodsAmountExclTax != null ? formatMoney(data.goodsAmountExclTax) : "—"}
        </InfoCard>
        <InfoCard label="税额（税率）">
          <span className="font-mono text-xs">
            {data.taxAmount != null ? formatMoney(data.taxAmount) : "—"}
            {data.taxRate != null ? `（${Number(data.taxRate) * 100}%）` : ""}
          </span>
        </InfoCard>
        <InfoCard label="已资本化附加费">
          {data.extraCostTotalBase != null ? formatMoney(data.extraCostTotalBase) : "—"}
        </InfoCard>
        <InfoCard label="明细数">{data.items.length} 项</InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>采购明细</SectionTitle>
      <B2Table<PurchaseOrderItem>
        columns={[
          {
            key: "skuCode",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "采购数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
          {
            key: "receivedQuantity",
            header: "已收数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.receivedQuantity}</span>,
          },
          {
            key: "remaining",
            header: "待收数量",
            className: "text-right",
            cell: (it) => {
              const rem = Math.max(0, it.quantity - it.receivedQuantity)
              return (
                <span className={`font-mono ${rem > 0 ? "text-amber-700 font-medium" : ""}`}>
                  {rem}
                </span>
              )
            },
          },
          {
            key: "unitPrice",
            header: "单价",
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
          {
            key: "allocatedExtraCostBase",
            header: "分摊附加费",
            className: "text-right",
            cell: (it) => (
              <span className="font-mono text-xs">
                {it.allocatedExtraCostBase != null ? formatMoney(it.allocatedExtraCostBase) : "—"}
              </span>
            ),
          },
          {
            key: "landedUnitCostBase",
            header: "落地单位成本",
            className: "text-right",
            cell: (it) => (
              <span className="font-mono font-medium">
                {it.landedUnitCostBase != null ? formatMoney(it.landedUnitCostBase) : "—"}
              </span>
            ),
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无采购明细"
      />

      <PurchaseCostPanels order={data} />

      {editOpen && <PurchaseOrderDialog open onOpenChange={setEditOpen} initial={data} />}
      <ReceiveOrderDialog open={receiveOpen} onOpenChange={setReceiveOpen} defaultPo={data} />
      <PurchaseReturnDialog open={returnOpen} onOpenChange={setReturnOpen} defaultPo={data} />
    </div>
  )
}
