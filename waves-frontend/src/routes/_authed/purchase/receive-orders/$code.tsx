import { createFileRoute, Link } from "@tanstack/react-router"
import { useReceiveOrder } from "@/lib/queries/use-purchase"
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
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/purchase/receive-orders/$code")({
  component: ReceiveOrderDetailPage,
})

function ReceiveOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useReceiveOrder(code)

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
          <CardTitle>收货单详情</CardTitle>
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
        <Link to="/purchase/receive-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.receiveOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">供应商：{data.supplierCode}</span>
            <span className="font-mono">仓库：{data.warehouseCode}</span>
            <StatusBadge
              value={data.status}
              labelMap={ReceiveOrderStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <h3 className="mb-2 font-medium">收货明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>采购单号</TableHead>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">收货数</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it, i) => (
                <TableRow key={`${it.purchaseOrderCode}-${it.skuCode}-${i}`}>
                  <TableCell className="font-mono">{it.purchaseOrderCode}</TableCell>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                </TableRow>
              ))}
              {data.items.length === 0 && (
                <TableRow>
                  <TableCell colSpan={3} className="text-muted-foreground py-4 text-center">
                    暂无明细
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
