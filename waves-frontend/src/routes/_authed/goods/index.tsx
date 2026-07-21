import { useState } from "react"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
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
import { ChevronLeftIcon, ChevronRightIcon } from "lucide-react"
import { ApiError } from "@/lib/api/client"
import { formatDateTime } from "@/lib/utils"
import { PAGE_SIZE_OPTIONS } from "@/lib/schemas/common"

export const Route = createFileRoute("/_authed/goods/")({
  component: GoodsListPage,
})

function GoodsListPage() {
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const { data, isLoading, error } = useGoodsList(page, size)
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
          <p className="text-destructive text-sm">加载失败：{(error as ApiError).message}</p>
          <Button variant="outline" size="sm" className="mt-3" onClick={() => location.reload()}>
            重试
          </Button>
        </CardContent>
      </Card>
    )
  }

  const total = data?.total ?? 0
  const totalPages = Math.max(1, Math.ceil(total / size))

  return (
    <Card>
      <CardHeader>
        <CardTitle>商品列表（{total} 条）</CardTitle>
      </CardHeader>
      <CardContent className="space-y-3">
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
            {data?.content.map((g) => (
              <TableRow
                key={g.id}
                className="cursor-pointer"
                onClick={() => navigate({ to: "/goods/$id", params: { id: String(g.id) } })}
              >
                <TableCell className="font-mono">{g.platformSku}</TableCell>
                <TableCell>{g.name}</TableCell>
                <TableCell>{g.salesPlatform}</TableCell>
                <TableCell>
                  <SalesStatusBadge status={g.salesStatus} />
                </TableCell>
                <TableCell className="font-mono">{g.relatedSkuCode ?? "—"}</TableCell>
                <TableCell>{formatDateTime(g.createdAt)}</TableCell>
              </TableRow>
            ))}
            {data && data.content.length === 0 && (
              <TableRow>
                <TableCell colSpan={6} className="text-muted-foreground py-8 text-center">
                  暂无商品
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>

        <div className="flex flex-wrap items-center justify-between gap-3 px-1 text-sm">
          <div className="text-muted-foreground">共 {total} 条</div>
          <div className="flex items-center gap-3">
            <div className="flex items-center gap-2">
              <span className="text-muted-foreground">每页</span>
              <select
                className="border-input bg-background h-8 rounded-md border px-2 text-sm"
                value={size}
                onChange={(e) => {
                  setSize(Number(e.target.value))
                  setPage(0)
                }}
              >
                {PAGE_SIZE_OPTIONS.map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </select>
            </div>
            <div className="flex items-center gap-1">
              <Button
                variant="outline"
                size="icon"
                className="size-8"
                disabled={page <= 0}
                onClick={() => setPage(page - 1)}
              >
                <ChevronLeftIcon className="size-4" />
              </Button>
              <span className="text-muted-foreground px-2">
                第 {page + 1} / {totalPages} 页
              </span>
              <Button
                variant="outline"
                size="icon"
                className="size-8"
                disabled={page >= totalPages - 1}
                onClick={() => setPage(page + 1)}
              >
                <ChevronRightIcon className="size-4" />
              </Button>
            </div>
          </div>
        </div>
      </CardContent>
    </Card>
  )
}
