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
import { PackageCreateDialog } from "@/features/orders/package-create-dialog"
import { ApiError } from "@/lib/api/client"
import { cancelFulfillmentOrder, createPackage, pickFulfillmentOrder } from "@/lib/api/order"
import { useFulfillmentOrder } from "@/lib/queries/use-order"
import { FulfillmentStatusLabels, PackageStatusLabels } from "@/lib/schemas/common"
import type { FulfillmentOrderResponse } from "@/lib/schemas/order"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/fulfillment-orders/$code")({
  component: FulfillmentOrderDetailPage,
})

function FulfillmentOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useFulfillmentOrder(code)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [pending, setPending] = useState<string | null>(null)
  const [pkgCreateOpen, setPkgCreateOpen] = useState(false)

  const activePackages = useMemo(
    () => (data?.packages ?? []).filter((p) => p.status !== "CANCELLED"),
    [data],
  )

  const packedBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const p of activePackages) {
      for (const it of p.items) {
        map[it.skuCode] = (map[it.skuCode] ?? 0) + it.quantity
      }
    }
    return map
  }, [activePackages])

  const alreadyPackaged = useMemo(
    () => Object.entries(packedBySku).map(([skuCode, quantity]) => ({ skuCode, quantity })),
    [packedBySku],
  )

  const hasRemainingToPack = useMemo(
    () => (data?.items ?? []).some((it) => (packedBySku[it.skuCode] ?? 0) < it.quantity),
    [data, packedBySku],
  )

  async function invalidateRelated() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["fulfillment-order"] }),
      queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      queryClient.invalidateQueries({ queryKey: ["package"] }),
      queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
      queryClient.invalidateQueries({ queryKey: ["inventory"] }),
    ])
  }

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await invalidateRelated()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  async function handleCreatePackage(values: {
    packageCode: string
    fulfillmentOrderCode: string
    items: { skuCode: string; quantity: number }[]
  }) {
    await createPackage(values)
    toast.success("包裹已创建")
    await invalidateRelated()
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const canCancel = data.status === "PENDING" || data.status === "PICKING"

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/orders/fulfillment-orders" domainLabel="履约订单" code={code} />

      <B2DetailHeader
        code={data.fulfillmentOrderCode}
        badge={<B2Badge status={data.status} labels={FulfillmentStatusLabels} />}
        subtitle={`仓库：${data.warehouseCode}`}
        actions={
          <>
            {data.status === "PENDING" && (
              <ActionButton
                label="拣货"
                pending={pending === "拣货"}
                disabled={pending !== null}
                onClick={() => run("拣货", () => pickFulfillmentOrder(code))}
              />
            )}
            {data.status === "PICKING" && (
              <Button
                size="sm"
                className="rounded-lg"
                disabled={pending !== null || !hasRemainingToPack}
                onClick={() => setPkgCreateOpen(true)}
              >
                创建包裹
              </Button>
            )}
            {canCancel && (
              <ConfirmActionButton
                label="取消"
                pending={pending === "取消"}
                disabled={pending !== null}
                confirmTitle={`确认取消履约单 ${data.fulfillmentOrderCode}？`}
                confirmDescription="取消后将作废关联出库单以释放锁定库存，并级联取消未交接的包裹。"
                onConfirm={() => run("取消", () => cancelFulfillmentOrder(code))}
              />
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="销售单号">
          <DocRef type="sales-order" code={data.salesOrderCode} />
        </InfoCard>
        <InfoCard label="发货仓库">{data.warehouseCode}</InfoCard>
        <InfoCard label="出库单号">
          <DocRef type="outbound-order" code={data.outboundOrderCode} />
        </InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={FulfillmentStatusLabels} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>履约明细</SectionTitle>
      <B2Table<FulfillmentOrderResponse["items"][number]>
        columns={[
          {
            key: "skuCode",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "履约数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
          {
            key: "packed",
            header: "已装数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{packedBySku[it.skuCode] ?? 0}</span>,
          },
          {
            key: "remaining",
            header: "待装数量",
            className: "text-right",
            cell: (it) => {
              const rem = Math.max(0, it.quantity - (packedBySku[it.skuCode] ?? 0))
              return (
                <span className={`font-mono ${rem > 0 ? "font-medium text-amber-700" : ""}`}>
                  {rem}
                </span>
              )
            },
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无履约明细"
      />

      <SectionTitle note={`${data.packages.length} 个`}>关联包裹</SectionTitle>
      <B2Table<FulfillmentOrderResponse["packages"][number]>
        columns={[
          {
            key: "packageCode",
            header: "包裹号",
            cell: (p) => <DocRef type="package" code={p.packageCode} />,
          },
          {
            key: "status",
            header: "状态",
            cell: (p) => <B2Badge status={p.status} labels={PackageStatusLabels} />,
          },
          {
            key: "shipmentCode",
            header: "运单号",
            cell: (p) => <DocRef type="shipment" code={p.shipmentCode} />,
          },
          {
            key: "weight",
            header: "重量",
            className: "text-right",
            cell: (p) => (
              <span className="font-mono">
                {p.weight != null ? `${Number(p.weight).toFixed(2)} kg` : "—"}
              </span>
            ),
          },
          {
            key: "items",
            header: "SKU 数",
            className: "text-right",
            cell: (p) => <span className="font-mono">{p.items.length}</span>,
          },
        ]}
        data={data.packages}
        rowKey={(p) => p.packageCode}
        onRowClick={(p) =>
          navigate({
            to: "/orders/packages/$code",
            params: { code: p.packageCode },
          })
        }
        emptyText="暂无包裹"
      />

      {pkgCreateOpen && (
        <PackageCreateDialog
          open
          onOpenChange={setPkgCreateOpen}
          fulfillmentOrderCode={data.fulfillmentOrderCode}
          fulfillmentItems={data.items}
          alreadyPackaged={alreadyPackaged}
          onSubmit={handleCreatePackage}
        />
      )}
    </div>
  )
}
