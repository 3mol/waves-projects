import { createFileRoute, Link } from "@tanstack/react-router"
import { useFulfillmentOrder } from "@/lib/queries/use-order"
import { StatusBadge } from "@/components/status-badge/status-badge"
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import { Button } from "@/components/ui/button"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import {
  FulfillmentStatusLabels,
  PackageStatusLabels,
} from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/orders/fulfillment-orders/$code")({
  component: FulfillmentOrderDetailPage,
})

function FulfillmentOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useFulfillmentOrder(code)

  if (isLoading) {
    return (
      <Card>
        <CardHeader>
          <Skeleton className="h-6 w-1/3" />
        </CardHeader>
        <CardContent>
          {Array.from({ length: 4 }).map((_, i) => (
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
          <CardTitle>履约订单详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">
            加载失败：{error?.message ?? "未知错误"}
          </p>
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/orders/fulfillment-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.fulfillmentOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">销售单：{data.salesOrderCode}</span>
            <span className="font-mono">仓库：{data.warehouseCode}</span>
            <StatusBadge
              value={data.status}
              labelMap={FulfillmentStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          {data.outboundOrderCode && (
            <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
              <dt className="text-muted-foreground">出库单号</dt>
              <dd className="font-mono">{data.outboundOrderCode}</dd>
            </dl>
          )}

          <h3 className="mt-6 mb-2 font-medium">履约明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">数量</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map(it => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                </TableRow>
              ))}
              {data.items.length === 0 && (
                <TableRow>
                  <TableCell colSpan={2} className="text-muted-foreground py-4 text-center">
                    暂无明细
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>

          <h3 className="mt-6 mb-2 font-medium">包裹（{data.packages.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>包裹号</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>运单号</TableHead>
                <TableHead className="text-right">重量</TableHead>
                <TableHead className="text-right">SKU 数</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.packages.map(p => (
                <TableRow key={p.packageCode}>
                  <TableCell className="font-mono">{p.packageCode}</TableCell>
                  <TableCell>
                    <StatusBadge
                      value={p.status}
                      labelMap={PackageStatusLabels}
                    />
                  </TableCell>
                  <TableCell className="font-mono">
                    {p.shipmentCode || "—"}
                  </TableCell>
                  <TableCell className="text-right">
                    {p.weight != null ? formatMoney(p.weight) : "—"}
                  </TableCell>
                  <TableCell className="text-right">{p.items.length}</TableCell>
                </TableRow>
              ))}
              {data.packages.length === 0 && (
                <TableRow>
                  <TableCell colSpan={5} className="text-muted-foreground py-4 text-center">
                    暂无包裹
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </div>
  )
}
