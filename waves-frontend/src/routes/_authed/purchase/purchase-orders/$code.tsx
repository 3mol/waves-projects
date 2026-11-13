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
  cancelPurchaseOrder,
  confirmPurchaseOrder,
  shipPurchaseOrder,
  submitPurchaseOrder,
} from "@/lib/api/purchase"
import { usePurchaseOrder } from "@/lib/queries/use-purchase"
import { PurchaseOrderStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/purchase-orders/$code")({
  component: PurchaseOrderDetailPage,
})

function PurchaseOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePurchaseOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["purchase-order"] })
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
          <CardTitle>采购单详情</CardTitle>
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
        <Link to="/purchase/purchase-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.purchaseOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">供应商：{data.supplierCode}</span>
              <StatusBadge value={data.status} labelMap={PurchaseOrderStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "DRAFT" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("提交", () => submitPurchaseOrder(code))}
              >
                {pending === "提交" ? "提交中…" : "提交"}
              </Button>
            )}
            {data.status === "SUBMITTED" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmPurchaseOrder(code))}
              >
                {pending === "确认" ? "确认中…" : "确认"}
              </Button>
            )}
            {data.status === "CONFIRMED" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("发运", () => shipPurchaseOrder(code))}
              >
                {pending === "发运" ? "发运中…" : "发运"}
              </Button>
            )}
            {data.status === "DRAFT" || data.status === "SUBMITTED" ? (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("作废", () => cancelPurchaseOrder(code))}
              >
                {pending === "作废" ? "作废中…" : "作废"}
              </Button>
            ) : null}
          </div>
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
              {data.items.map((it) => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                  <TableCell className="text-right">{it.receivedQuantity}</TableCell>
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
    </div>
  )
}
