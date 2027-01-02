import { PermissionGate } from "@/components/auth/permission-gate"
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
import { FulfillmentCreateDialog } from "@/features/orders/fulfillment-create-dialog"
import { OrderToPurchaseDialog } from "@/features/purchase/order-to-purchase-dialog"
import { ApiError } from "@/lib/api/client"
import {
  cancelSalesOrder,
  confirmSalesOrder,
  createFulfillmentOrder,
  retryMatchSalesOrder,
} from "@/lib/api/order"
import { useWarehouseOptions } from "@/lib/queries/use-inventory"
import { useFulfillmentsBySalesOrder, useSalesOrder } from "@/lib/queries/use-order"
import {
  FulfillmentStatusLabels,
  SalesOrderStatusLabels,
  SalesPlatformLabels,
} from "@/lib/schemas/common"
import type { FulfillmentOrderResponse, SalesOrderItem } from "@/lib/schemas/order"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/sales-orders/$code")({
  component: SalesOrderDetailPage,
})

function SalesOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useSalesOrder(code)
  const { data: fulfillments } = useFulfillmentsBySalesOrder(code)
  const [foCreateOpen, setFoCreateOpen] = useState(false)
  const [autoPoOpen, setAutoPoOpen] = useState(false)
  const { data: warehousePage } = useWarehouseOptions(foCreateOpen)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [pending, setPending] = useState<string | null>(null)

  const warehouseOptions = useMemo(
    () =>
      (warehousePage?.content ?? [])
        .filter((w) => w.status === 1)
        .map((w) => ({ value: w.code, label: w.name })),
    [warehousePage],
  )

  const alreadyFulfilledBySku = useMemo(() => {
    const map: Record<string, number> = {}
    for (const f of fulfillments ?? []) {
      if (f.status === "CANCELLED") continue
      for (const it of f.items) {
        map[it.skuCode] = (map[it.skuCode] ?? 0) + it.quantity
      }
    }
    return map
  }, [fulfillments])

  const hasRemainingFulfillment = useMemo(() => {
    if (!data) return false
    const orderedBySku = new Map<string, number>()
    for (const it of data.items) {
      if (!it.productSku) continue
      orderedBySku.set(it.productSku, (orderedBySku.get(it.productSku) ?? 0) + it.quantity)
    }
    for (const [sku, qty] of orderedBySku.entries()) {
      if (qty > (alreadyFulfilledBySku[sku] ?? 0)) return true
    }
    return false
  }, [data, alreadyFulfilledBySku])

  const hasShippedFulfillment = useMemo(
    () => (fulfillments ?? []).some((f) => f.status === "SHIPPED"),
    [fulfillments],
  )

  async function invalidateRelated() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      queryClient.invalidateQueries({ queryKey: ["fulfillment-order"] }),
      queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
      queryClient.invalidateQueries({ queryKey: ["inventory"] }),
      queryClient.invalidateQueries({ queryKey: ["package"] }),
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

  async function handleCreateFulfillment(values: {
    fulfillmentOrderCode: string
    salesOrderCode: string
    warehouseCode: string
    items: { skuCode: string; quantity: number }[]
  }) {
    const fo = await createFulfillmentOrder(values)
    toast.success("履约单已创建")
    await invalidateRelated()
    navigate({
      to: "/orders/fulfillment-orders/$code",
      params: { code: fo.fulfillmentOrderCode },
    })
  }

  const matchedPurchaseItems = useMemo(
    () =>
      (data?.items ?? [])
        .filter((it): it is typeof it & { productSku: string } => Boolean(it.productSku))
        .map((it) => ({ skuCode: it.productSku, quantity: it.quantity })),
    [data],
  )

  if (isLoading) return <B2DetailSkeleton cards={5} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const canCreateFulfillment =
    (data.status === "CONFIRMED" || data.status === "FULFILLING") && hasRemainingFulfillment
  const canCancel =
    data.status === "PENDING" ||
    ((data.status === "CONFIRMED" || data.status === "FULFILLING") && !hasShippedFulfillment)

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/orders/sales-orders" domainLabel="销售订单" code={code} />

      <B2DetailHeader
        code={data.salesOrderCode}
        badge={<B2Badge status={data.status} labels={SalesOrderStatusLabels} />}
        subtitle={`店铺：${data.shopCode} · 平台：${SalesPlatformLabels[data.salesPlatform]}`}
        actions={
          <>
            {data.status === "ABNORMAL" && (
              <ActionButton
                label="重新匹配商品"
                pending={pending === "重新匹配商品"}
                disabled={pending !== null}
                onClick={() => run("重新匹配商品", () => retryMatchSalesOrder(code))}
              />
            )}
            {data.status === "PENDING" && (
              <ActionButton
                label="确认"
                pending={pending === "确认"}
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmSalesOrder(code))}
              />
            )}
            {matchedPurchaseItems.length > 0 && (
              <PermissionGate permission="purchase:order:write">
                <Button
                  size="sm"
                  variant="outline"
                  className="rounded-lg"
                  disabled={pending !== null}
                  onClick={() => setAutoPoOpen(true)}
                >
                  一键生成采购单
                </Button>
              </PermissionGate>
            )}
            {canCreateFulfillment && (
              <Button
                size="sm"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setFoCreateOpen(true)}
              >
                生成履约单
              </Button>
            )}
            {canCancel && (
              <ConfirmActionButton
                label="取消"
                pending={pending === "取消"}
                disabled={pending !== null}
                confirmTitle={`确认取消销售订单 ${data.salesOrderCode}？`}
                confirmDescription="取消后订单不可恢复，未发货的关联履约单将一并取消并释放锁定库存。"
                onConfirm={() => run("取消", () => cancelSalesOrder(code))}
              />
            )}
          </>
        }
      />

      {data.status === "ABNORMAL" && (
        <div className="rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
          <div className="font-medium">
            异常待处理订单{data.abnormalReason ? `（${data.abnormalReason}）` : ""}
          </div>
          <div className="mt-1 text-xs text-amber-800">
            {data.abnormalDetail ??
              "存在未匹配的平台 SKU，完成商品绑定上架后将自动解锁或点击右上角「重新匹配商品」。"}
          </div>
        </div>
      )}

      <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
        <InfoCard label="所属店铺">
          <span className="font-mono">{data.shopCode}</span>
        </InfoCard>
        <InfoCard label="平台订单号">{data.platformOrderNo || "—"}</InfoCard>
        <InfoCard label="销售平台">{SalesPlatformLabels[data.salesPlatform]}</InfoCard>
        <InfoCard label="总金额">{formatMoney(data.totalAmount)}</InfoCard>
        <InfoCard label="明细数">{data.items.length} 项</InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>订单明细</SectionTitle>
      <B2Table<SalesOrderItem>
        columns={[
          {
            key: "platformSku",
            header: "平台 SKU",
            cell: (it) => <span className="font-mono text-xs">{it.platformSku}</span>,
          },
          {
            key: "productSku",
            header: "产品 SKU（实发）",
            cell: (it) => <DocRef type="sku" code={it.productSku} />,
          },
          {
            key: "quantity",
            header: "数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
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
        ]}
        data={data.items}
        rowKey={(it) => it.platformSku}
        emptyText="暂无订单明细"
      />

      <SectionTitle note={`${(fulfillments ?? []).length} 单`}>关联履约单</SectionTitle>
      <B2Table<FulfillmentOrderResponse>
        columns={[
          {
            key: "fulfillmentOrderCode",
            header: "履约单号",
            cell: (f) => <DocRef type="fulfillment-order" code={f.fulfillmentOrderCode} />,
          },
          {
            key: "warehouseCode",
            header: "发货仓库",
            cell: (f) => <span className="font-mono text-xs">{f.warehouseCode}</span>,
          },
          {
            key: "outboundOrderCode",
            header: "出库单号",
            cell: (f) => <DocRef type="outbound-order" code={f.outboundOrderCode} />,
          },
          {
            key: "items",
            header: "SKU 数",
            className: "text-right",
            cell: (f) => <span className="font-mono">{f.items.length}</span>,
          },
          {
            key: "packages",
            header: "包裹数",
            className: "text-right",
            cell: (f) => <span className="font-mono">{f.packages.length}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (f) => <B2Badge status={f.status} labels={FulfillmentStatusLabels} />,
          },
        ]}
        data={fulfillments ?? []}
        rowKey={(f) => f.fulfillmentOrderCode}
        onRowClick={(f) =>
          navigate({
            to: "/orders/fulfillment-orders/$code",
            params: { code: f.fulfillmentOrderCode },
          })
        }
        emptyText="暂无关联履约单"
      />

      {foCreateOpen && (
        <FulfillmentCreateDialog
          open
          onOpenChange={setFoCreateOpen}
          salesOrderCode={data.salesOrderCode}
          salesOrderItems={data.items}
          alreadyFulfilledBySku={alreadyFulfilledBySku}
          warehouseOptions={warehouseOptions}
          onSubmit={handleCreateFulfillment}
        />
      )}

      <OrderToPurchaseDialog
        open={autoPoOpen}
        onOpenChange={setAutoPoOpen}
        salesOrderCode={data.salesOrderCode}
        initialItems={matchedPurchaseItems}
      />
    </div>
  )
}
