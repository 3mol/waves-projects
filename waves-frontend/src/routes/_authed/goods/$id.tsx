import { createFileRoute, Link } from "@tanstack/react-router"
import { useGoods } from "@/lib/queries/use-goods"
import { SalesStatusBadge } from "@/components/status-badge/sales-status-badge"
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import { Button } from "@/components/ui/button"
import { ApiError } from "@/lib/api/client"
import { formatDateTime } from "@/lib/utils"
import { ArrowLeft } from "lucide-react"

export const Route = createFileRoute("/_authed/goods/$id")({
  component: GoodsDetailPage,
})

function GoodsDetailPage() {
  const { id } = Route.useParams()
  const { data, isLoading, error } = useGoods(id)

  if (isLoading) {
    return (
      <Card>
        <CardHeader>
          <Skeleton className="h-6 w-1/3" />
        </CardHeader>
        <CardContent>
          {Array.from({ length: 5 }).map((_, i) => (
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
          <CardTitle>商品详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">
            加载失败：{(error as ApiError | null)?.message ?? "未知错误"}
          </p>
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <Button
        asChild
        variant="ghost"
        size="sm"
        className="w-fit"
      >
        <Link to="/goods">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader>
          <CardTitle>{data.name}</CardTitle>
          <CardDescription className="flex items-center gap-3">
            <span className="font-mono">{data.platformSku}</span>
            <SalesStatusBadge status={data.salesStatus} />
          </CardDescription>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">商品 ID</dt>
            <dd className="font-mono">{data.id}</dd>

            <dt className="text-muted-foreground">销售 ID</dt>
            <dd className="font-mono">{data.salesId}</dd>

            <dt className="text-muted-foreground">销售平台</dt>
            <dd>{data.salesPlatform}</dd>

            <dt className="text-muted-foreground">关联 SKU</dt>
            <dd className="font-mono">
              {data.relatedSkuCode
                ? `${data.relatedSkuCode}${
                    data.relatedSkuName ? `（${data.relatedSkuName}）` : ""
                  }`
                : "—"}
            </dd>

            <dt className="text-muted-foreground">创建时间</dt>
            <dd>{formatDateTime(data.createdAt)}</dd>

            <dt className="text-muted-foreground">更新时间</dt>
            <dd>{formatDateTime(data.updatedAt)}</dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">商品属性</h3>
          <AttributeList items={data.productAttributes} />

          <h3 className="mt-6 mb-2 font-medium">平台属性</h3>
          <AttributeList items={data.platformAttributes} />
        </CardContent>
      </Card>
    </div>
  )
}

function AttributeList({
  items,
}: {
  items: { code: string; name: string; value: string; unit: string }[]
}) {
  if (items.length === 0) {
    return <p className="text-muted-foreground text-sm">暂无属性</p>
  }
  return (
    <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
      {items.map(a => (
        <div
          key={a.code}
          className="bg-muted/40 rounded-md border px-3 py-2 text-sm"
        >
          <div className="text-muted-foreground text-xs">{a.name}</div>
          <div>
            {a.value}
            {a.unit ? ` ${a.unit}` : ""}
          </div>
        </div>
      ))}
    </div>
  )
}
