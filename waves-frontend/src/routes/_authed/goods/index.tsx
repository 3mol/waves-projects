import { createFileRoute, Link, useNavigate } from "@tanstack/react-router"
import { useGoodsList } from "@/lib/queries/use-goods"
import { SalesStatusBadge } from "@/components/status-badge/sales-status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { Skeleton } from "@/components/ui/skeleton"
import { ApiError } from "@/lib/api/client"
import { formatDateTime } from "@/lib/utils"

export const Route = createFileRoute("/_authed/goods/")({
  component: GoodsListPage,
})

function GoodsListPage() {
  const { data, isLoading, error } = useGoodsList()
  const navigate = useNavigate()

  if (isLoading) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>商品列表</CardTitle>
        </CardHeader>
        <CardContent>
          {Array.from({ length: 5 }).map((_, i) => (
            <Skeleton key={i} className="mb-2 h-9 w-full" />
          ))}
        </CardContent>
      </Card>
    )
  }

  if (error) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>商品列表</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">
            加载失败：{(error as ApiError).message}
          </p>
          <Button
            variant="outline"
            size="sm"
            className="mt-3"
            onClick={() => location.reload()}
          >
            重试
          </Button>
        </CardContent>
      </Card>
    )
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>商品列表（{data?.length ?? 0} 条）</CardTitle>
      </CardHeader>
      <CardContent>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>平台 SKU</TableHead>
              <TableHead>商品名称</TableHead>
              <TableHead>销售平台</TableHead>
              <TableHead>销售状态</TableHead>
              <TableHead>关联 SKU</TableHead>
              <TableHead>创建时间</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {data?.map(g => (
              <TableRow
                key={g.id}
                className="cursor-pointer"
                onClick={() =>
                  navigate({ to: "/goods/$id", params: { id: String(g.id) } })
                }
              >
                <TableCell className="font-mono">{g.platformSku}</TableCell>
                <TableCell>{g.name}</TableCell>
                <TableCell>{g.salesPlatform}</TableCell>
                <TableCell>
                  <SalesStatusBadge status={g.salesStatus} />
                </TableCell>
                <TableCell className="font-mono">
                  {g.relatedSkuCode ?? "—"}
                </TableCell>
                <TableCell>{formatDateTime(g.createdAt)}</TableCell>
              </TableRow>
            ))}
            {data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={6} className="text-muted-foreground py-8 text-center">
                  暂无商品。
                  <Link to="/goods" className="text-primary ml-2 underline">
                    刷新
                  </Link>
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </CardContent>
    </Card>
  )
}
