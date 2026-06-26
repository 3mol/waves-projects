import { createFileRoute, Link } from "@tanstack/react-router"
import { useTransferOrder } from "@/lib/queries/use-transfer"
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
  TransferStatusLabels,
  BoxStatusLabels,
} from "@/lib/schemas/common"
import { formatDateTime } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/$code")({
  component: TransferOrderDetailPage,
})

function TransferOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useTransferOrder(code)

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
          <CardTitle>调拨单详情</CardTitle>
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
        <Link to="/transfers/transfer-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.transferOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">
              {data.fromWarehouseCode} → {data.toWarehouseCode}
            </span>
            <StatusBadge
              value={data.status}
              labelMap={TransferStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">出库单</dt>
            <dd className="font-mono">{data.outboundOrderCode || "—"}</dd>
            <dt className="text-muted-foreground">明细数</dt>
            <dd>{data.items.length} 项</dd>
            <dt className="text-muted-foreground">箱数</dt>
            <dd>{data.boxes.length} 箱</dd>
            <dt className="text-muted-foreground">确认时间</dt>
            <dd>{formatDateTime(data.confirmedAt)}</dd>
            <dt className="text-muted-foreground">完成时间</dt>
            <dd>{formatDateTime(data.completedAt)}</dd>
            {data.remark && (
              <>
                <dt className="text-muted-foreground">备注</dt>
                <dd>{data.remark}</dd>
              </>
            )}
          </dl>

          <h3 className="mt-6 mb-2 font-medium">调拨明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">需求数</TableHead>
                <TableHead className="text-right">已交运</TableHead>
                <TableHead className="text-right">已签收</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map(it => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">
                    {it.dispatchedQuantity}
                  </TableCell>
                  <TableCell className="text-right">
                    {it.deliveredQuantity}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>

          <h3 className="mt-6 mb-2 font-medium">箱列表（{data.boxes.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>箱号</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>关联运单</TableHead>
                <TableHead className="text-right">SKU 数</TableHead>
                <TableHead>交运时间</TableHead>
                <TableHead>签收时间</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.boxes.map(b => (
                <TableRow key={b.boxCode}>
                  <TableCell className="font-mono">{b.boxCode}</TableCell>
                  <TableCell>
                    <StatusBadge
                      value={b.status}
                      labelMap={BoxStatusLabels}
                    />
                  </TableCell>
                  <TableCell className="font-mono">
                    {b.shipmentCode || "—"}
                  </TableCell>
                  <TableCell className="text-right">{b.items.length}</TableCell>
                  <TableCell>{formatDateTime(b.dispatchedAt)}</TableCell>
                  <TableCell>{formatDateTime(b.deliveredAt)}</TableCell>
                </TableRow>
              ))}
              {data.boxes.length === 0 && (
                <TableRow>
                  <TableCell colSpan={6} className="text-muted-foreground py-4 text-center">
                    暂无箱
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
