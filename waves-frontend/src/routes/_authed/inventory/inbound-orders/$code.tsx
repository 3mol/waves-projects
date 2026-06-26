import { createFileRoute, Link } from "@tanstack/react-router"
import { useInboundOrder } from "@/lib/queries/use-inventory"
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
  InboundOrderStatusLabels,
  InboundSourceTypeLabels,
} from "@/lib/schemas/common"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/inventory/inbound-orders/$code")({
  component: InboundOrderDetailPage,
})

function InboundOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useInboundOrder(code)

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
          <CardTitle>入库单详情</CardTitle>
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
        <Link to="/inventory/inbound-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.inboundOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">仓库：{data.warehouseCode}</span>
            <span>
              来源：{InboundSourceTypeLabels[data.sourceType] ?? data.sourceType}
            </span>
            <StatusBadge
              value={data.status}
              labelMap={InboundOrderStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          {data.sourceCode && (
            <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
              <dt className="text-muted-foreground">来源单号</dt>
              <dd className="font-mono">{data.sourceCode}</dd>
            </dl>
          )}

          <h3 className="mt-6 mb-2 font-medium">入库明细（{data.items.length}）</h3>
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
        </CardContent>
      </Card>
    </div>
  )
}
