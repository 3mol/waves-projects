import { createFileRoute, Link } from "@tanstack/react-router"
import { useSettlementOrder } from "@/lib/queries/use-settlement"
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
  SettlementOrderStatusLabels,
  SettlementDirectionLabels,
  CounterpartyTypeLabels,
  SettlementSourceTypeLabels,
  PaymentChannelLabels,
  PaymentDirectionLabels,
} from "@/lib/schemas/common"
import { formatMoney, formatDateTime, formatDate } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute(
  "/_authed/settlements/settlement-orders/$code",
)({
  component: SettlementOrderDetailPage,
})

function SettlementOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useSettlementOrder(code)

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
          <CardTitle>结算单详情</CardTitle>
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
        <Link to="/settlements/settlement-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.settlementOrderCode}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <StatusBadge
              value={data.direction}
              labelMap={SettlementDirectionLabels}
            />
            <span>
              {CounterpartyTypeLabels[data.counterpartyType] ??
                data.counterpartyType}
              ：{data.counterpartyName || data.counterpartyCode}
            </span>
            <StatusBadge
              value={data.status}
              labelMap={SettlementOrderStatusLabels}
            />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">账期</dt>
            <dd>
              {formatDate(data.periodStart)} ~ {formatDate(data.periodEnd)}
            </dd>
            <dt className="text-muted-foreground">总金额</dt>
            <dd>{formatMoney(data.totalAmount)}</dd>
            <dt className="text-muted-foreground">已付金额</dt>
            <dd>{formatMoney(data.paidAmount)}</dd>
            <dt className="text-muted-foreground">创建时间</dt>
            <dd>{formatDateTime(data.createdAt)}</dd>
            <dt className="text-muted-foreground">确认时间</dt>
            <dd>{formatDateTime(data.confirmedAt)}</dd>
            <dt className="text-muted-foreground">对账时间</dt>
            <dd>{formatDateTime(data.reconciledAt)}</dd>
            <dt className="text-muted-foreground">关闭时间</dt>
            <dd>{formatDateTime(data.closedAt)}</dd>
            {data.remark && (
              <>
                <dt className="text-muted-foreground">备注</dt>
                <dd>{data.remark}</dd>
              </>
            )}
          </dl>

          <h3 className="mt-6 mb-2 font-medium">结算明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>明细号</TableHead>
                <TableHead>来源</TableHead>
                <TableHead>来源号</TableHead>
                <TableHead className="text-right">金额</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map(it => (
                <TableRow key={it.itemCode}>
                  <TableCell className="font-mono">{it.itemCode}</TableCell>
                  <TableCell>
                    {SettlementSourceTypeLabels[it.sourceType] ?? it.sourceType}
                  </TableCell>
                  <TableCell className="font-mono">{it.sourceCode}</TableCell>
                  <TableCell className="text-right">
                    {formatMoney(it.amount)}
                  </TableCell>
                </TableRow>
              ))}
              {data.items.length === 0 && (
                <TableRow>
                  <TableCell colSpan={4} className="text-muted-foreground py-4 text-center">
                    暂无明细
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>

          <h3 className="mt-6 mb-2 font-medium">收付款记录（{data.payments.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>付款号</TableHead>
                <TableHead>方向</TableHead>
                <TableHead>渠道</TableHead>
                <TableHead className="text-right">金额</TableHead>
                <TableHead>付款时间</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.payments.map(p => (
                <TableRow key={p.paymentCode}>
                  <TableCell className="font-mono">{p.paymentCode}</TableCell>
                  <TableCell>
                    {PaymentDirectionLabels[p.direction]}
                  </TableCell>
                  <TableCell>{PaymentChannelLabels[p.channel]}</TableCell>
                  <TableCell className="text-right">
                    {formatMoney(p.amount)}
                  </TableCell>
                  <TableCell>{formatDateTime(p.paidAt)}</TableCell>
                </TableRow>
              ))}
              {data.payments.length === 0 && (
                <TableRow>
                  <TableCell colSpan={5} className="text-muted-foreground py-4 text-center">
                    暂无收付款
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
