import { createFileRoute, Link } from "@tanstack/react-router"
import { usePurchaseOrder } from "@/lib/queries/use-purchase"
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
import { PurchaseOrderStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/purchase/purchase-orders/$code")({
  component: PurchaseOrderDetailPage,
})

function PurchaseOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePurchaseOrder(code)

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
          <CardTitle>采购单详情</CardTitle>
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
        <Link to="/purchase/purchase-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.purchaseOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">供应商：{data.supplierCode}</span>
            <StatusBadge
              value={data.status}
              labelMap={PurchaseOrderStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">总金额</dt>
            <dd>{formatMoney(data.totalAmount)}</dd>
            <dt className="text-muted-foreground">明细数</dt>
            <dd>{data.items.length} 项</dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">采购明细</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">数量</TableHead>
                <TableHead className="text-right">已收</TableHead>
                <TableHead className="text-right">单价</TableHead>
                <TableHead className="text-right">小计</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map(it => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">
                    {it.receivedQuantity}
                  </TableCell>
                  <TableCell className="text-right">
                    {formatMoney(it.unitPrice)}
                  </TableCell>
                  <TableCell className="text-right">
                    {formatMoney(
                      Number(it.unitPrice) * it.quantity,
                    )}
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
