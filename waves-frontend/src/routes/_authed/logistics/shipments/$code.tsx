import { createFileRoute, Link } from "@tanstack/react-router"
import { useShipment } from "@/lib/queries/use-logistics"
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
import { Badge } from "@/components/ui/badge"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ShipmentStatusLabels } from "@/lib/schemas/common"
import { formatMoney, formatDateTime } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/logistics/shipments/$code")({
  component: ShipmentDetailPage,
})

function ShipmentDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useShipment(code)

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
          <CardTitle>运单详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">
            加载失败：{error?.message ?? "未知错误"}
          </p>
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
        <CardHeader>
          <CardTitle>{data.shipmentCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">跟踪号：{data.trackingNo || "—"}</span>
            <StatusBadge
              value={data.status}
              labelMap={ShipmentStatusLabels}
            />
          </CardDescription>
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
                : data.logisticsAttributes.map(a => (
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
              {timeline.map(ev => (
                <TableRow key={ev.id}>
                  <TableCell className="whitespace-nowrap">
                    {formatDateTime(ev.eventTime)}
                  </TableCell>
                  <TableCell>{ev.location || "—"}</TableCell>
                  <TableCell>{ev.description}</TableCell>
                  <TableCell className="font-mono">
                    {ev.statusCode || "—"}
                  </TableCell>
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
    </div>
  )
}
