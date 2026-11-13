import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { FulfillmentCreateDialog } from "@/features/orders/fulfillment-create-dialog"
import { ApiError } from "@/lib/api/client"
import { cancelSalesOrder, confirmSalesOrder, createFulfillmentOrder } from "@/lib/api/order"
import { useWarehouseList } from "@/lib/queries/use-inventory"
import { useSalesOrder } from "@/lib/queries/use-order"
import { SalesOrderStatusLabels, SalesPlatformLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/sales-orders/$code")({
  component: SalesOrderDetailPage,
})

function SalesOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useSalesOrder(code)
  const { content: warehouses } = useWarehouseList()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [pending, setPending] = useState<string | null>(null)
  const [foCreateOpen, setFoCreateOpen] = useState(false)

  const warehouseOptions = useMemo(
    () => (warehouses ?? []).map((w) => ({ value: w.code, label: w.name })),
    [warehouses],
  )

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["sales-order"] })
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
    await queryClient.invalidateQueries({ queryKey: ["sales-order"] })
    await queryClient.invalidateQueries({ queryKey: ["fulfillment-order"] })
    navigate({
      to: "/orders/fulfillment-orders/$code",
      params: { code: fo.fulfillmentOrderCode },
    })
  }

  if (isLoading) {
    return (
      <Card>
        <CardHeader>
          <Skeleton className="h-6 w-1/3" />
        </CardHeader>
        <CardContent>
          {Array.from({ length: 4 }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行，无稳定 id，索引作 key 安全
            <Skeleton key={i} className="mb-3 h-5 w-full" />
          ))}
        </CardContent>
      </Card>
    )
  }

  if (error || !data) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>销售订单详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/orders/sales-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.salesOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span>平台：{SalesPlatformLabels[data.salesPlatform]}</span>
              <StatusBadge value={data.status} labelMap={SalesOrderStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "PENDING" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmSalesOrder(code))}
              >
                {pending === "确认" ? "确认中…" : "确认"}
              </Button>
            )}
            {data.status === "CONFIRMED" && (
              <Button size="sm" onClick={() => setFoCreateOpen(true)}>
                生成履约单
              </Button>
            )}
            {data.status === "PENDING" && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("取消", () => cancelSalesOrder(code))}
              >
                {pending === "取消" ? "取消中…" : "取消"}
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">平台订单号</dt>
            <dd className="font-mono">{data.platformOrderNo || "—"}</dd>
            <dt className="text-muted-foreground">总金额</dt>
            <dd>{formatMoney(data.totalAmount)}</dd>
            <dt className="text-muted-foreground">明细数</dt>
            <dd>{data.items.length} 项</dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">订单明细</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>平台 SKU</TableHead>
                <TableHead>产品 SKU（实发）</TableHead>
                <TableHead className="text-right">数量</TableHead>
                <TableHead className="text-right">单价</TableHead>
                <TableHead className="text-right">小计</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it) => (
                <TableRow key={it.platformSku}>
                  <TableCell className="font-mono">{it.platformSku}</TableCell>
                  <TableCell className="font-mono">{it.productSku}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">{formatMoney(it.unitPrice)}</TableCell>
                  <TableCell className="text-right">
                    {formatMoney(Number(it.unitPrice) * it.quantity)}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent>
      </Card>

      {foCreateOpen && (
        <FulfillmentCreateDialog
          open
          onOpenChange={setFoCreateOpen}
          salesOrderCode={data.salesOrderCode}
          salesOrderItems={data.items}
          warehouseOptions={warehouseOptions}
          onSubmit={handleCreateFulfillment}
        />
      )}
    </div>
  )
}
