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
import {
  cancelOutboundOrder,
  confirmOutboundOrder,
  confirmPartialOutboundOrder,
} from "@/lib/api/inventory"
import { useOutboundOrder } from "@/lib/queries/use-inventory"
import { OutboundOrderStatusLabels, OutboundSourceTypeLabels } from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/inventory/outbound-orders/$code")({
  component: OutboundOrderDetailPage,
})

function OutboundOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useOutboundOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["outbound-order"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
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
          <CardTitle>出库单详情</CardTitle>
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
        <Link to="/inventory/outbound-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.outboundOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">仓库：{data.warehouseCode}</span>
              <span>来源：{OutboundSourceTypeLabels[data.sourceType] ?? data.sourceType}</span>
              <StatusBadge value={data.status} labelMap={OutboundOrderStatusLabels} />
            </CardDescription>
          </div>
          {data.status === "PROCESSING" && (
            <div className="flex gap-2">
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("全部确认", () => confirmOutboundOrder(code))}
              >
                {pending === "全部确认" ? "确认中…" : "全部确认"}
              </Button>
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("部分确认", () => confirmPartialOutboundOrder(code))}
              >
                {pending === "部分确认" ? "确认中…" : "部分确认"}
              </Button>
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("作废", () => cancelOutboundOrder(code))}
              >
                {pending === "作废" ? "作废中…" : "作废"}
              </Button>
            </div>
          )}
        </CardHeader>
        <CardContent>
          {data.sourceCode && (
            <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
              <dt className="text-muted-foreground">来源单号</dt>
              <dd className="font-mono">{data.sourceCode}</dd>
            </dl>
          )}

          <h3 className="mt-6 mb-2 font-medium">出库明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">需求数</TableHead>
                <TableHead className="text-right">已确认</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it) => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">{it.confirmedQuantity}</TableCell>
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
