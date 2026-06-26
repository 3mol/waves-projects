import { createFileRoute, Link } from "@tanstack/react-router"
import { usePackage } from "@/lib/queries/use-order"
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
import { PackageStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/orders/packages/$code")({
  component: PackageDetailPage,
})

function PackageDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePackage(code)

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
          <CardTitle>包裹详情</CardTitle>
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
        <Link to="/orders/packages">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.packageCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">履约单：{data.fulfillmentOrderCode}</span>
            <span className="font-mono">运单：{data.shipmentCode || "—"}</span>
            <StatusBadge
              value={data.status}
              labelMap={PackageStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">重量</dt>
            <dd>{data.weight != null ? formatMoney(data.weight) : "—"}</dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">包裹明细（{data.items.length}）</h3>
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
