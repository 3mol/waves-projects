import { StatusBadge } from "@/components/status-badge/status-badge"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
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
  completeShipment,
  markShipmentDelivered,
  markShipmentException,
  pickupShipment,
  printShipmentLabel,
} from "@/lib/api/logistics"
import { useShipment } from "@/lib/queries/use-logistics"
import { ShipmentStatusLabels } from "@/lib/schemas/common"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/logistics/shipments/$code")({
  component: ShipmentDetailPage,
})

function ShipmentDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useShipment(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [excOpen, setExcOpen] = useState(false)
  const [excDesc, setExcDesc] = useState("")

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["shipment"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  async function submitException() {
    if (!excDesc.trim()) {
      toast.error("请输入异常描述")
      return
    }
    await run("标记异常", () => markShipmentException(code, excDesc))
    setExcOpen(false)
    setExcDesc("")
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
          <CardTitle>运单详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  const timeline = [...data.events].sort(
    (a, b) => new Date(b.eventTime).getTime() - new Date(a.eventTime).getTime(),
  )

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/logistics/shipments">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.shipmentCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">跟踪号：{data.trackingNo || "—"}</span>
              <StatusBadge value={data.status} labelMap={ShipmentStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "CREATED" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("打印面单", () => printShipmentLabel(code))}
              >
                {pending === "打印面单" ? "处理中…" : "打印面单"}
              </Button>
            )}
            {data.status === "LABEL_PRINTED" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("揽收", () => pickupShipment(code))}
              >
                {pending === "揽收" ? "处理中…" : "揽收"}
              </Button>
            )}
            {data.status !== "COMPLETED" && data.status !== "EXCEPTION" && (
              <>
                {data.status !== "DELIVERED" && (
                  <Button
                    size="sm"
                    variant="outline"
                    disabled={pending !== null}
                    onClick={() => run("标记签收", () => markShipmentDelivered(code))}
                  >
                    {pending === "标记签收" ? "处理中…" : "标记签收"}
                  </Button>
                )}
                {data.status === "DELIVERED" && (
                  <Button
                    size="sm"
                    disabled={pending !== null}
                    onClick={() => run("完成", () => completeShipment(code))}
                  >
                    {pending === "完成" ? "处理中…" : "完成"}
                  </Button>
                )}
                <Button size="sm" variant="outline" onClick={() => setExcOpen(true)}>
                  标记异常
                </Button>
              </>
            )}
          </div>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">包裹号</dt>
            <dd className="font-mono">{data.packageCode}</dd>
            <dt className="text-muted-foreground">渠道</dt>
            <dd className="font-mono">{data.channelCode}</dd>
            <dt className="text-muted-foreground">目的国</dt>
            <dd>{data.destinationCountry || "—"}</dd>
            <dt className="text-muted-foreground">目的区域</dt>
            <dd>{data.destinationZone || "—"}</dd>
            <dt className="text-muted-foreground">重量</dt>
            <dd>{data.weight ? `${data.weight} kg` : "—"}</dd>
            <dt className="text-muted-foreground">运费</dt>
            <dd>{formatMoney(data.freight)}</dd>
            <dt className="text-muted-foreground">物流属性</dt>
            <dd className="flex flex-wrap gap-1">
              {data.logisticsAttributes.length === 0
                ? "—"
                : data.logisticsAttributes.map((a) => (
                    <Badge key={a} variant="outline" className="text-xs">
                      {a}
                    </Badge>
                  ))}
            </dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">物流轨迹（{timeline.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>时间</TableHead>
                <TableHead>地点</TableHead>
                <TableHead>事件</TableHead>
                <TableHead>状态码</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {timeline.map((ev) => (
                <TableRow key={ev.id}>
                  <TableCell className="whitespace-nowrap">
                    {formatDateTime(ev.eventTime)}
                  </TableCell>
                  <TableCell>{ev.location || "—"}</TableCell>
                  <TableCell>{ev.description}</TableCell>
                  <TableCell className="font-mono">{ev.statusCode || "—"}</TableCell>
                </TableRow>
              ))}
              {timeline.length === 0 && (
                <TableRow>
                  <TableCell colSpan={4} className="text-muted-foreground py-4 text-center">
                    暂无轨迹
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </CardContent>
      </Card>

      <Dialog open={excOpen} onOpenChange={setExcOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>标记运单异常</DialogTitle>
            <DialogDescription>请描述异常情况</DialogDescription>
          </DialogHeader>
          <Input
            placeholder="异常描述"
            value={excDesc}
            onChange={(e) => setExcDesc(e.target.value)}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setExcOpen(false)}>
              取消
            </Button>
            <Button onClick={submitException} disabled={pending !== null}>
              {pending === "标记异常" ? "提交中…" : "确认"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
