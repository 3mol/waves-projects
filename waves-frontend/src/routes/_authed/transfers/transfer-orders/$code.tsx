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
import { cancelTransferOrder, confirmTransferOrder, listTransferFlows } from "@/lib/api/transfer"
import { useTransferOrder } from "@/lib/queries/use-transfer"
import {
  BoxStatusLabels,
  ProcessLabelLabels,
  TransferFlowKindLabels,
  TransferStatusLabels,
} from "@/lib/schemas/common"
import type { TransferFlowResponse } from "@/lib/schemas/transfer"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/$code")({
  component: TransferOrderDetailPage,
})

function TransferOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useTransferOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  // 数量流水（审计/回溯）：确认后才有内容，懒加载一次
  const [flows, setFlows] = useState<TransferFlowResponse[] | null>(null)

  // biome-ignore lint/correctness/useExhaustiveDependencies: 流水仅随状态跃迁刷新一次，依赖整个 data 会在任何字段变化时重查
  useEffect(() => {
    if (!data || data.status === "DRAFT") return
    listTransferFlows(code)
      .then(setFlows)
      .catch(() => setFlows([]))
  }, [data?.status, code])

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["transfer-order"] })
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
          <CardTitle>调拨单详情</CardTitle>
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
        <Link to="/transfers/transfer-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.transferOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">
                {data.fromWarehouseCode} → {data.toWarehouseCode}
              </span>
              <StatusBadge value={data.status} labelMap={TransferStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "DRAFT" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmTransferOrder(code))}
              >
                {pending === "确认" ? "确认中…" : "确认"}
              </Button>
            )}
            {data.status === "DRAFT" && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("作废", () => cancelTransferOrder(code))}
              >
                {pending === "作废" ? "作废中…" : "作废"}
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">调拨计划</dt>
            <dd className="font-mono">{data.transferPlanCode || "—"}</dd>
            <dt className="text-muted-foreground">履约单</dt>
            <dd className="font-mono">{data.fulfillmentCode || "—"}</dd>
            <dt className="text-muted-foreground">出库单</dt>
            <dd className="font-mono">{data.outboundOrderCode || "—"}</dd>
            <dt className="text-muted-foreground">明细数</dt>
            <dd>{data.items.length} 项</dd>
            <dt className="text-muted-foreground">箱数</dt>
            <dd>{data.boxes.length} 箱</dd>
            {data.labels.length > 0 && (
              <>
                <dt className="text-muted-foreground">标记</dt>
                <dd>{data.labels.map((l) => ProcessLabelLabels[l] ?? l).join("、")}</dd>
              </>
            )}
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
                <TableHead className="text-right">已取消</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it) => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">{it.dispatchedQuantity}</TableCell>
                  <TableCell className="text-right">{it.deliveredQuantity}</TableCell>
                  <TableCell className="text-right">{it.cancelledQuantity}</TableCell>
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
              {data.boxes.map((b) => (
                <TableRow key={b.boxCode}>
                  <TableCell className="font-mono">{b.boxCode}</TableCell>
                  <TableCell>
                    <StatusBadge value={b.status} labelMap={BoxStatusLabels} />
                  </TableCell>
                  <TableCell className="font-mono">{b.shipmentCode || "—"}</TableCell>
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

          {flows !== null && (
            <>
              <h3 className="mt-6 mb-2 font-medium">数量流水（{flows.length}）</h3>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>类型</TableHead>
                    <TableHead>SKU</TableHead>
                    <TableHead className="text-right">数量</TableHead>
                    <TableHead>来源</TableHead>
                    <TableHead>时间</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {flows.map((f, i) => (
                    <TableRow key={`${f.sourceRef}-${i}`}>
                      <TableCell>{TransferFlowKindLabels[f.kind] ?? f.kind}</TableCell>
                      <TableCell className="font-mono">{f.skuCode}</TableCell>
                      <TableCell className="text-right">{f.qty}</TableCell>
                      <TableCell className="font-mono text-xs">{f.sourceRef}</TableCell>
                      <TableCell>{formatDateTime(f.createdAt)}</TableCell>
                    </TableRow>
                  ))}
                  {flows.length === 0 && (
                    <TableRow>
                      <TableCell colSpan={5} className="text-muted-foreground py-4 text-center">
                        暂无流水
                      </TableCell>
                    </TableRow>
                  )}
                </TableBody>
              </Table>
            </>
          )}
        </CardContent>
      </Card>
    </div>
  )
}
