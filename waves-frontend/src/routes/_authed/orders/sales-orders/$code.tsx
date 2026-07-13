import { createFileRoute, Link } from "@tanstack/react-router"
import { useSalesOrder } from "@/lib/queries/use-order"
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
  SalesOrderStatusLabels,
  SalesPlatformLabels,
} from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/orders/sales-orders/$code")({
  component: SalesOrderDetailPage,
})

function SalesOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useSalesOrder(code)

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
          <CardTitle>销售订单详情</CardTitle>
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
        <Link to="/orders/sales-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.salesOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span>平台：{SalesPlatformLabels[data.salesPlatform]}</span>
            <StatusBadge
              value={data.status}
              labelMap={SalesOrderStatusLabels}
            />
          </CardDescription>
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
              {data.items.map(it => (
                <TableRow key={it.platformSku}>
                  <TableCell className="font-mono">{it.platformSku}</TableCell>
                  <TableCell className="font-mono">{it.productSku}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">
                    {formatMoney(it.unitPrice)}
                  </TableCell>
                  <TableCell className="text-right">
                    {formatMoney(Number(it.unitPrice) * it.quantity)}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </div>
  )
}
