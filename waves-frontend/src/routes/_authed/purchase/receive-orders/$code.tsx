import { Button } from "@/components/ui/button"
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
import { PurchaseReturnDialog } from "@/features/purchase/purchase-return-dialog"
import { ApiError } from "@/lib/api/client"
import { confirmReceiveOrder } from "@/lib/api/purchase"
import { usePurchaseOrder, useReceiveOrder } from "@/lib/queries/use-purchase"
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import type { ReceiveOrderResponse } from "@/lib/schemas/purchase"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/receive-orders/$code")({
  component: ReceiveOrderDetailPage,
})

function ReceiveOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useReceiveOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState(false)
  const [returnOpen, setReturnOpen] = useState(false)

  const linkedPoCodes = Array.from(new Set((data?.items ?? []).map((it) => it.purchaseOrderCode)))
  const singlePoCode = linkedPoCodes.length === 1 ? linkedPoCodes[0] : undefined
  const { data: linkedPo } = usePurchaseOrder(
    data?.status === "CONFIRMED" ? singlePoCode : undefined,
  )

  async function handleConfirm() {
    setPending(true)
    try {
      await confirmReceiveOrder(code)
      toast.success("收货已确认并入库")
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["receive-order"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
        queryClient.invalidateQueries({ queryKey: ["settlement-item"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(false)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  type ReceiveItemRow = ReceiveOrderResponse["items"][number]

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/purchase/receive-orders" domainLabel="收货单" code={code} />

      <B2DetailHeader
        code={data.receiveOrderCode}
        badge={<B2Badge status={data.status} labels={ReceiveOrderStatusLabels} />}
        subtitle={`供应商：${data.supplierCode} · 仓库：${data.warehouseCode}`}
        actions={
          <>
            {data.status === "DRAFT" && (
              <ActionButton label="确认收货" pending={pending} onClick={handleConfirm} />
            )}
            {data.status === "CONFIRMED" && (
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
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
        <InfoCard label="收货仓库">{data.warehouseCode}</InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={ReceiveOrderStatusLabels} />
        </InfoCard>
        <InfoCard label="关联入库单">
          {data.status === "CONFIRMED" ? (
            <DocRef type="inbound-order" code={`IB-${data.receiveOrderCode}`} />
          ) : (
            "—"
          )}
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>收货明细</SectionTitle>
      <B2Table<ReceiveItemRow>
        columns={[
          {
            key: "purchaseOrderCode",
            header: "采购单号",
            cell: (it) => <DocRef type="purchase-order" code={it.purchaseOrderCode} />,
          },
          {
            key: "skuCode",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "收货数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
        ]}
        data={data.items}
        rowKey={(it) => `${it.purchaseOrderCode}-${it.skuCode}`}
        emptyText="暂无明细"
      />

      <PurchaseReturnDialog
        open={returnOpen}
        onOpenChange={setReturnOpen}
        defaultPo={linkedPo ?? undefined}
        defaultSupplierCode={data.supplierCode}
      />
    </div>
  )
}
