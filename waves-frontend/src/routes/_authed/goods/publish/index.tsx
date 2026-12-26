import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { B2Badge, B2PageHeader, B2Table } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { useActiveShops } from "@/lib/queries/use-base"
import { useSpuListingList } from "@/lib/queries/use-spu-publish"
import {
  type SpuChannelListingResponse,
  type SpuPublishStatus,
  SpuPublishStatusLabels,
  SpuPublishStatusSchema,
} from "@/lib/schemas/spu-publish"
import { paginationSearchSchema } from "@/lib/search"
import { formatDateTime } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"
import { z } from "zod"

const publishListSearchSchema = paginationSearchSchema.extend({
  shopCode: z.string().optional(),
  spuCode: z.string().optional(),
  publishStatus: SpuPublishStatusSchema.optional(),
})

export const Route = createFileRoute("/_authed/goods/publish/")({
  validateSearch: publishListSearchSchema,
  component: SpuPublishListPage,
})

function SpuPublishListPage() {
  const search = Route.useSearch()
  const navigate = useNavigate()
  const [spuInput, setSpuInput] = useState(search.spuCode ?? "")
  const { data: activeShops } = useActiveShops()

  const { content, pagination, isLoading, error } = useSpuListingList({
    shopCode: search.shopCode || undefined,
    spuCode: search.spuCode || undefined,
    publishStatus: search.publishStatus,
  })

  function updateSearch(patch: Partial<z.infer<typeof publishListSearchSchema>>) {
    navigate({
      to: "/goods/publish",
      search: (prev) => ({ ...prev, ...patch }),
    })
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="商品刊登"
        actions={
          <Button
            size="sm"
            variant="outline"
            className="rounded-lg"
            onClick={() => navigate({ to: "/goods/spus" })}
          >
            选择 SPU 刊登
          </Button>
        }
      />

      <div className="flex flex-wrap items-center gap-2">
        <select
          aria-label="按店铺筛选"
          className="bg-background h-9 rounded-md border px-3 text-sm"
          value={search.shopCode ?? ""}
          onChange={(e) => updateSearch({ shopCode: e.target.value || undefined, page: 0 })}
        >
          <option value="">全部店铺</option>
          {(activeShops ?? []).map((s) => (
            <option key={s.shopCode} value={s.shopCode}>
              {s.shopCode} - {s.shopName}
            </option>
          ))}
        </select>

        <select
          aria-label="按刊登状态筛选"
          className="bg-background h-9 rounded-md border px-3 text-sm"
          value={search.publishStatus ?? ""}
          onChange={(e) =>
            updateSearch({
              publishStatus: (e.target.value as SpuPublishStatus) || undefined,
              page: 0,
            })
          }
        >
          <option value="">全部状态</option>
          {SpuPublishStatusSchema.options.map((st) => (
            <option key={st} value={st}>
              {SpuPublishStatusLabels[st]}
            </option>
          ))}
        </select>

        <form
          className="flex items-center gap-1.5"
          onSubmit={(e) => {
            e.preventDefault()
            updateSearch({ spuCode: spuInput.trim() || undefined, page: 0 })
          }}
        >
          <Input
            aria-label="SPU 编码筛选"
            value={spuInput}
            onChange={(e) => setSpuInput(e.target.value)}
            placeholder="搜索 SPU 编码"
            className="h-9 w-48 text-sm"
          />
          <Button type="submit" size="sm" variant="outline" className="h-9 rounded-md">
            查询
          </Button>
        </form>
      </div>

      <B2Table<SpuChannelListingResponse>
        columns={[
          {
            key: "spuCode",
            header: "SPU 编码",
            cell: (row) => <DocRef type="spu" code={row.spuCode} />,
          },
          {
            key: "shopCode",
            header: "店铺",
            cell: (row) => <span className="font-mono text-xs">{row.shopCode}</span>,
          },
          {
            key: "title",
            header: "刊登标题 / 链接标识",
            cell: (row) => (
              <div className="min-w-0">
                <div className="truncate font-medium">{row.title}</div>
                <div className="text-muted-foreground font-mono text-[11px]">{row.handle}</div>
              </div>
            ),
          },
          {
            key: "publishStatus",
            header: "状态",
            cell: (row) => <B2Badge status={row.publishStatus} labels={SpuPublishStatusLabels} />,
          },
          {
            key: "externalProductId",
            header: "外部商品 ID",
            cell: (row) =>
              row.externalProductId ? (
                <span className="font-mono text-xs">{row.externalProductId}</span>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            key: "lastErrorMessage",
            header: "失败原因",
            cell: (row) =>
              row.lastErrorMessage ? (
                <span className="block max-w-60 truncate text-xs text-red-700">
                  {row.lastErrorMessage}
                </span>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (row) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(row.updatedAt)}</span>
            ),
          },
          {
            key: "actions",
            header: "",
            className: "text-right",
            cell: (row) => (
              <Button
                type="button"
                size="sm"
                variant="outline"
                className="h-7 rounded-md text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  navigate({
                    to: "/goods/spus/$code/publish",
                    params: { code: row.spuCode },
                    search: { shopCode: row.shopCode },
                  })
                }}
              >
                打开工作台
              </Button>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(row) => String(row.id ?? `${row.spuCode}:${row.shopCode}`)}
        onRowClick={(row) =>
          navigate({
            to: "/goods/spus/$code/publish",
            params: { code: row.spuCode },
            search: { shopCode: row.shopCode },
          })
        }
        emptyText="暂无刊登记录，可前往 SPU 列表选择商品发起刊登"
      />
    </div>
  )
}
