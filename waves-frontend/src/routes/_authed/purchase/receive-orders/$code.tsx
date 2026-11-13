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
import { ApiError } from "@/lib/api/client"
import { confirmReceiveOrder } from "@/lib/api/purchase"
import { useReceiveOrder } from "@/lib/queries/use-purchase"
import { ReceiveOrderStatusLabels } from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/receive-orders/$code")({
  component: ReceiveOrderDetailPage,
})

function ReceiveOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useReceiveOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState(false)

  async function handleConfirm() {
    setPending(true)
    try {
      await confirmReceiveOrder(code)
      toast.success("已确认")
      await queryClient.invalidateQueries({ queryKey: ["receive-order"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(false)
    }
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
          <CardTitle>收货单详情</CardTitle>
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
        <Link to="/purchase/receive-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.receiveOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">供应商：{data.supplierCode}</span>
              <span className="font-mono">仓库：{data.warehouseCode}</span>
              <StatusBadge value={data.status} labelMap={ReceiveOrderStatusLabels} />
            </CardDescription>
          </div>
          {data.status === "DRAFT" && (
            <Button size="sm" disabled={pending} onClick={handleConfirm}>
              {pending ? "确认中…" : "确认收货"}
            </Button>
          )}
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
