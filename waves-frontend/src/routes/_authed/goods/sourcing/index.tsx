import { PermissionGate } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent } from "@/components/ui/card"
import { Input } from "@/components/ui/input"
import { B2Badge, B2PageHeader, B2Table } from "@/features/common/b2"
import { CreateSourcingJobDialog } from "@/features/goods/sourcing/create-sourcing-job-dialog"
import { formatSupplierBadge } from "@/features/goods/sourcing/sourcing-utils"
import {
  useIgnoreSourcingDraft,
  useRecentSourcingJobs,
  useSourcingDraftList,
  useSourcingProviders,
  useSyncSourcingJob,
} from "@/lib/queries/use-sourcing"
import {
  type SourcingDraftStatus,
  SourcingDraftStatusLabels,
  SourcingDraftStatusSchema,
  type SourcingDraftSummaryResponse,
  SourcingJobStatusLabels,
} from "@/lib/schemas/sourcing"
import { paginationSearchSchema } from "@/lib/search"
import { formatDateTime } from "@/lib/utils"
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router"
import { Images, Plus, RefreshCw } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const sourcingListSearchSchema = paginationSearchSchema.extend({
  draftStatus: SourcingDraftStatusSchema.optional(),
  keyword: z.string().optional(),
  sourceOfferId: z.string().optional(),
  jobCode: z.string().optional(),
})

export const Route = createFileRoute("/_authed/goods/sourcing/")({
  validateSearch: sourcingListSearchSchema,
  component: SourcingInboxPage,
})

function SourcingInboxPage() {
  const search = Route.useSearch()
  const navigate = useNavigate()
  const [keywordInput, setKeywordInput] = useState(search.keyword ?? "")
  const [dialogOpen, setDialogOpen] = useState(false)

  const { data: providersInfo } = useSourcingProviders()
  const { data: recentJobsPage } = useRecentSourcingJobs()
  const syncJob = useSyncSourcingJob()
  const ignoreDraft = useIgnoreSourcingDraft()

  const { content, pagination, isLoading, error } = useSourcingDraftList({
    draftStatus: search.draftStatus,
    keyword: search.keyword || undefined,
    sourceOfferId: search.sourceOfferId || undefined,
    jobCode: search.jobCode || undefined,
  })

  const apifyAvailable = providersInfo?.providers.find(
    (p) => p.providerCode === "APIFY_1688",
  )?.available
  const recentJobs = recentJobsPage?.content ?? []

  function updateSearch(patch: Partial<z.infer<typeof sourcingListSearchSchema>>) {
    navigate({
      to: "/goods/sourcing",
      search: (prev) => ({ ...prev, ...patch }),
    })
  }

  async function handleSync(jobCode: string) {
    try {
      const updated = await syncJob.mutateAsync(jobCode)
      toast.success(`任务 ${jobCode} 状态：${SourcingJobStatusLabels[updated.status]}`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "同步任务失败")
    }
  }

  async function handleIgnoreToggle(draft: SourcingDraftSummaryResponse) {
    const restore = draft.draftStatus === "IGNORED"
    try {
      await ignoreDraft.mutateAsync({ draftCode: draft.draftCode, restore })
      toast.success(restore ? "已恢复为待清洗草稿" : "已忽略该草稿")
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "操作失败")
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="货源采集"
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <Badge variant={apifyAvailable ? "default" : "secondary"}>
              {apifyAvailable ? "Apify 就绪" : "仅 Mock 通道"}
            </Badge>
            <Button size="sm" variant="outline" className="rounded-lg" asChild>
              <Link to="/base/assets" search={{ bizScope: "GOODS" }}>
                <Images className="mr-1.5 size-3.5" />
                素材中心
              </Link>
            </Button>
            <PermissionGate permission="goods:sourcing:write">
              <Button size="sm" className="rounded-lg" onClick={() => setDialogOpen(true)}>
                <Plus className="mr-1.5 size-4" />
                新建 1688 采集
              </Button>
            </PermissionGate>
          </div>
        }
      />

      {recentJobs.length > 0 ? (
        <Card>
          <CardContent className="space-y-2 py-3">
            <div className="text-muted-foreground text-xs font-medium">最近采集任务</div>
            <div className="flex flex-col gap-2">
              {recentJobs.slice(0, 4).map((job) => (
                <div
                  key={job.jobCode}
                  className="bg-muted/30 flex flex-wrap items-center gap-2 rounded-md border px-3 py-2 text-xs"
                >
                  <span className="font-mono font-medium">{job.jobCode}</span>
                  <B2Badge status={job.status} labels={SourcingJobStatusLabels} />
                  <span className="text-muted-foreground">{job.provider}</span>
                  <span>
                    请求 {job.totalRequested} / 成功 {job.succeededCount} / 失败 {job.failedCount}
                  </span>
                  <span className="text-muted-foreground ml-auto font-mono">
                    {formatDateTime(job.updatedAt)}
                  </span>
                  {(job.status === "RUNNING" || job.status === "PENDING") && (
                    <PermissionGate permission="goods:sourcing:write">
                      <Button
                        size="sm"
                        variant="outline"
                        className="h-6 px-2 text-xs"
                        disabled={syncJob.isPending}
                        onClick={() => handleSync(job.jobCode)}
                      >
                        <RefreshCw className="mr-1 size-3" />
                        立即同步
                      </Button>
                    </PermissionGate>
                  )}
                </div>
              ))}
            </div>
          </CardContent>
        </Card>
      ) : null}

      <div className="flex flex-wrap items-center gap-2">
        <select
          aria-label="按草稿状态筛选"
          className="bg-background h-9 rounded-md border px-3 text-sm"
          value={search.draftStatus ?? ""}
          onChange={(e) =>
            updateSearch({
              draftStatus: (e.target.value as SourcingDraftStatus) || undefined,
              page: 0,
            })
          }
        >
          <option value="">全部状态</option>
          {SourcingDraftStatusSchema.options.map((st) => (
            <option key={st} value={st}>
              {SourcingDraftStatusLabels[st]}
            </option>
          ))}
        </select>

        <form
          className="flex items-center gap-1.5"
          onSubmit={(e) => {
            e.preventDefault()
            updateSearch({ keyword: keywordInput.trim() || undefined, page: 0 })
          }}
        >
          <Input
            aria-label="搜索关键词或 offerId"
            value={keywordInput}
            onChange={(e) => setKeywordInput(e.target.value)}
            placeholder="搜索标题 / offerId / 草稿编码"
            className="h-9 w-64 text-sm"
          />
          <Button type="submit" size="sm" variant="outline" className="h-9 rounded-md">
            查询
          </Button>
        </form>
      </div>

      <B2Table<SourcingDraftSummaryResponse>
        columns={[
          {
            key: "thumb",
            header: "封面",
            cell: (row) =>
              row.thumbnailUrl ? (
                <img
                  src={row.thumbnailUrl}
                  alt={row.title}
                  className="bg-muted size-11 rounded border object-cover"
                />
              ) : (
                <div className="bg-muted text-muted-foreground flex size-11 items-center justify-center rounded border text-[10px]">
                  无图
                </div>
              ),
          },
          {
            key: "title",
            header: "商品标题 / OfferID",
            cell: (row) => (
              <div className="max-w-xs min-w-0">
                <div className="truncate font-medium">{row.title}</div>
                {row.titleTranslated ? (
                  <div className="text-muted-foreground truncate text-[11px]">
                    {row.titleTranslated}
                  </div>
                ) : null}
                <div className="text-muted-foreground font-mono text-[11px]">
                  #{row.sourceOfferId} · {row.draftCode}
                </div>
              </div>
            ),
          },
          {
            key: "price",
            header: "1688 成本 / MOQ",
            cell: (row) => (
              <div className="text-xs">
                <div className="font-mono font-medium">
                  ¥{row.priceMin ?? "-"}
                  {row.priceMax != null && row.priceMax !== row.priceMin ? `~${row.priceMax}` : ""}
                </div>
                <div className="text-muted-foreground">MOQ {row.minOrderQuantity ?? "-"}</div>
              </div>
            ),
          },
          {
            key: "sku",
            header: "SKU / 重量",
            cell: (row) => (
              <div className="text-xs">
                <div>
                  {row.selectedSkuCount} / {row.skuCount}
                </div>
                <div className="text-muted-foreground font-mono">
                  {row.unitWeightKg != null ? `${row.unitWeightKg}kg` : "-"}
                </div>
              </div>
            ),
          },
          {
            key: "supplier",
            header: "供应商",
            cell: (row) => {
              const badge = formatSupplierBadge(row.supplierBadge)
              return (
                <div className="max-w-[160px] text-xs">
                  <div className="truncate">{row.supplierCompanyName ?? "-"}</div>
                  {badge ? (
                    <Badge variant="outline" className="mt-0.5 text-[10px]">
                      {badge}
                    </Badge>
                  ) : null}
                </div>
              )
            },
          },
          {
            key: "status",
            header: "状态",
            cell: (row) => (
              <div className="flex flex-col items-start gap-1">
                <B2Badge status={row.draftStatus} labels={SourcingDraftStatusLabels} />
                {row.mediaFailedCount > 0 ? (
                  <Badge variant="destructive" className="text-[10px]">
                    {row.mediaFailedCount} 图失败
                  </Badge>
                ) : null}
              </div>
            ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (row) => (
              <span className="text-muted-foreground font-mono text-xs">
                {formatDateTime(row.updatedAt)}
              </span>
            ),
          },
          {
            key: "actions",
            header: "操作",
            cell: (row) => (
              <div className="flex flex-wrap items-center gap-1.5">
                <Button size="sm" variant="outline" className="h-7 px-2 text-xs" asChild>
                  <Link to="/goods/sourcing/$draftCode" params={{ draftCode: row.draftCode }}>
                    {row.draftStatus === "DRAFT" ? "去清洗入库" : "查看"}
                  </Link>
                </Button>
                {row.mediaCollectionName ? (
                  <Button
                    size="sm"
                    variant="ghost"
                    className="h-7 px-2 text-xs"
                    title="在素材中心查看该商品集合"
                    asChild
                  >
                    <Link
                      to="/base/assets"
                      search={{ bizScope: "GOODS", keyword: row.mediaCollectionName }}
                    >
                      <Images className="size-3.5" />
                    </Link>
                  </Button>
                ) : null}
                {row.importedSpuCode ? (
                  <Button size="sm" variant="ghost" className="h-7 px-2 text-xs" asChild>
                    <Link to="/goods/spus/$code" params={{ code: row.importedSpuCode }}>
                      查看 SPU
                    </Link>
                  </Button>
                ) : (
                  <PermissionGate permission="goods:sourcing:write">
                    <Button
                      size="sm"
                      variant="ghost"
                      className="h-7 px-2 text-xs"
                      onClick={() => handleIgnoreToggle(row)}
                    >
                      {row.draftStatus === "IGNORED" ? "恢复" : "忽略"}
                    </Button>
                  </PermissionGate>
                )}
              </div>
            ),
          },
        ]}
        rowKey={(row) => row.draftCode}
        data={content ?? []}
        loading={isLoading}
        error={error instanceof Error ? error : null}
        pagination={pagination}
        emptyText="暂无采集草稿，点击右上角「新建 1688 采集」开始"
      />

      <CreateSourcingJobDialog
        open={dialogOpen}
        onOpenChange={setDialogOpen}
        providersInfo={providersInfo}
      />
    </div>
  )
}
