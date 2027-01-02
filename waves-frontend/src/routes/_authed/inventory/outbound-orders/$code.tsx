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
import { OutboundPartialConfirmDialog } from "@/features/inventory/outbound-partial-confirm-dialog"
import { ApiError } from "@/lib/api/client"
import { cancelOutboundOrder, confirmOutboundOrder } from "@/lib/api/inventory"
import { useOutboundOrder } from "@/lib/queries/use-inventory"
import { OutboundOrderStatusLabels, OutboundSourceTypeLabels } from "@/lib/schemas/common"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/inventory/outbound-orders/$code")({
  component: OutboundOrderDetailPage,
})

function OutboundOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useOutboundOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [partialOpen, setPartialOpen] = useState(false)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-transaction"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={error?.message} />

  const isProcessing = data.status === "PROCESSING"
  const canPartialConfirm = isProcessing && data.sourceType === "TRANSFER"

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/inventory/outbound-orders" domainLabel="出库单" code={code} />

      <B2DetailHeader
        code={data.outboundOrderCode}
        badge={<B2Badge status={data.status} labels={OutboundOrderStatusLabels} />}
        subtitle={`仓库：${data.warehouseCode}`}
        actions={
          isProcessing ? (
            <>
              <ActionButton
                label="全部确认"
                pending={pending === "全部确认"}
                disabled={pending !== null}
                onClick={() => run("全部确认", () => confirmOutboundOrder(code))}
              />
              {canPartialConfirm && (
                <ActionButton
                  label="部分确认"
                  variant="outline"
                  pending={false}
                  disabled={pending !== null}
                  onClick={() => setPartialOpen(true)}
                />
              )}
              <ConfirmActionButton
                label="作废"
                pending={pending === "作废"}
                disabled={pending !== null}
                confirmTitle={`确认作废出库单 ${data.outboundOrderCode}？`}
                confirmDescription="作废后将释放该出库单已锁定的库存，操作不可恢复。"
                onConfirm={() => run("作废", () => cancelOutboundOrder(code))}
              />
            </>
          ) : undefined
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="仓库编码">{data.warehouseCode}</InfoCard>
        <InfoCard label="来源类型">
          {OutboundSourceTypeLabels[data.sourceType] ?? data.sourceType}
        </InfoCard>
        <InfoCard label="来源单号">
          <DocRef
            type={resolveSourceDocType(data.sourceType, data.sourceCode)}
            code={data.sourceCode}
          />
        </InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={OutboundOrderStatusLabels} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>出库明细</SectionTitle>
      <B2Table
        columns={[
          {
            key: "sku",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "需求数",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
          {
            key: "confirmedQuantity",
            header: "已确认",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.confirmedQuantity}</span>,
          },
          {
            key: "remaining",
            header: "待确认余量",
            className: "text-right",
            cell: (it) => {
              const rem = Math.max(0, it.quantity - it.confirmedQuantity)
              return (
                <span className={`font-mono ${rem > 0 ? "text-amber-700 font-medium" : ""}`}>
                  {rem}
                </span>
              )
            },
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无明细"
      />

      <OutboundPartialConfirmDialog open={partialOpen} onOpenChange={setPartialOpen} order={data} />
    </div>
  )
}
