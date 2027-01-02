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
import { deliverMultiPackageBox, dispatchMultiPackageShipment } from "@/lib/api/logistics"
import { useMultiPackageShipment } from "@/lib/queries/use-logistics"
import { BoxStatusLabels, ShipmentStatusLabels } from "@/lib/schemas/common"
import type { MultiPackageShipmentBox } from "@/lib/schemas/logistics"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/logistics/multi-package-shipments/$code")({
  component: MultiPackageShipmentDetailPage,
})

function MultiPackageShipmentDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useMultiPackageShipment(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["multi-package-shipment"] }),
        queryClient.invalidateQueries({ queryKey: ["transfer-order"] }),
        queryClient.invalidateQueries({ queryKey: ["transfer-fulfillment"] }),
        queryClient.invalidateQueries({ queryKey: ["inbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
      ])
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={8} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const destination =
    [data.destinationCountry, data.destinationZone].filter(Boolean).join(" / ") || "—"

  return (
    <div className="space-y-5">
      <B2Breadcrumb
        backTo="/logistics/multi-package-shipments"
        domainLabel="多包裹货件"
        code={code}
      />

      <B2DetailHeader
        code={data.shipmentCode}
        badge={<B2Badge status={data.status} labels={ShipmentStatusLabels} />}
        subtitle={`目的仓：${data.destinationWarehouseCode}`}
        actions={
          data.status === "CREATED" ? (
            <ActionButton
              label="发运"
              pending={pending === "发运"}
              disabled={pending !== null}
              onClick={() => run("发运", () => dispatchMultiPackageShipment(code))}
            />
          ) : undefined
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="跟踪号">{data.trackingNo || "—"}</InfoCard>
        <InfoCard label="物流渠道">{data.channelCode}</InfoCard>
        <InfoCard label="目的仓库">{data.destinationWarehouseCode}</InfoCard>
        <InfoCard label="目的国 / 区域">{destination}</InfoCard>
        <InfoCard label="重量">
          {data.weight != null ? `${Number(data.weight).toFixed(2)} kg` : "—"}
        </InfoCard>
        <InfoCard label="运费">
          {data.freight != null && data.currencyCode && data.currencyCode !== "CNY"
            ? `${data.currencyCode} `
            : ""}
          {formatMoney(data.freight)}
        </InfoCard>
        <InfoCard label="发运时间">{formatDateTime(data.dispatchedAt) || "—"}</InfoCard>
        <InfoCard label="完成时间">{formatDateTime(data.completedAt) || "—"}</InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.boxes.length} 箱 · 全部签收后自动推进调拨入库`}>
        货件箱清单
      </SectionTitle>
      <B2Table<MultiPackageShipmentBox>
        columns={[
          {
            key: "boxCode",
            header: "箱号",
            cell: (b) => <span className="font-mono text-xs">{b.boxCode}</span>,
          },
          {
            key: "transferOrderCode",
            header: "关联调拨单",
            cell: (b) => <DocRef type="transfer-order" code={b.transferOrderCode} />,
          },
          {
            key: "items",
            header: "箱内明细",
            cell: (b) => (
              <span className="text-muted-foreground font-mono text-xs">
                {b.items.map((it) => `${it.skuCode} × ${it.quantity}`).join("、") || "—"}
              </span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (b) => <B2Badge status={b.status} labels={BoxStatusLabels} />,
          },
          {
            key: "deliveredAt",
            header: "签收时间",
            cell: (b) => formatDateTime(b.deliveredAt) || "—",
          },
          {
            key: "actions",
            header: "",
            className: "text-right w-28",
            cell: (b) =>
              data.status === "IN_TRANSIT" && b.status === "DISPATCHED" ? (
                <ActionButton
                  label="签收此箱"
                  pending={pending === `签收 ${b.boxCode}`}
                  disabled={pending !== null}
                  onClick={() =>
                    run(`签收 ${b.boxCode}`, () => deliverMultiPackageBox(code, b.boxCode))
                  }
                />
              ) : null,
          },
        ]}
        data={data.boxes}
        rowKey={(b) => b.boxCode}
        emptyText="暂无箱"
      />
    </div>
  )
}
