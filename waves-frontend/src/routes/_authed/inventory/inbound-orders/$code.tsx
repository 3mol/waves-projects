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
import { DocRef, resolveSourceDocType } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import { confirmInboundOrder } from "@/lib/api/inventory"
import { useInboundOrder } from "@/lib/queries/use-inventory"
import { InboundOrderStatusLabels, InboundSourceTypeLabels } from "@/lib/schemas/common"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/inventory/inbound-orders/$code")({
  component: InboundOrderDetailPage,
})

function InboundOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useInboundOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState(false)

  async function handleConfirm() {
    setPending(true)
    try {
      await confirmInboundOrder(code)
      toast.success("已确认入库")
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["inbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-transaction"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(false)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={error?.message} />

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/inventory/inbound-orders" domainLabel="入库单" code={code} />

      <B2DetailHeader
        code={data.inboundOrderCode}
        badge={<B2Badge status={data.status} labels={InboundOrderStatusLabels} />}
        subtitle={`仓库：${data.warehouseCode}`}
        actions={
          data.status === "PROCESSING" ? (
            <ActionButton label="确认入库" pending={pending} onClick={handleConfirm} />
          ) : undefined
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="仓库编码">{data.warehouseCode}</InfoCard>
        <InfoCard label="来源类型">
          {InboundSourceTypeLabels[data.sourceType] ?? data.sourceType}
        </InfoCard>
        <InfoCard label="来源单号">
          <DocRef
            type={resolveSourceDocType(data.sourceType, data.sourceCode)}
            code={data.sourceCode}
          />
        </InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={InboundOrderStatusLabels} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>入库明细</SectionTitle>
      <B2Table
        columns={[
          {
            key: "sku",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无明细"
      />
    </div>
  )
}
