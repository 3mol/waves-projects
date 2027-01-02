import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import {
  B2Badge,
  B2PageHeader,
  B2Table,
  ConfirmActionButton,
  FilterChips,
} from "@/features/common/b2"
import { DltDetailSheet } from "@/features/ops/dlt-detail-sheet"
import { IgnoreDltDialog } from "@/features/ops/ignore-dlt-dialog"
import { OutboxDetailSheet } from "@/features/ops/outbox-detail-sheet"
import { ApiError } from "@/lib/api/client"
import { ignoreDltEvent, replayDltBatch, replayDltEvent, retryOutboxEvent } from "@/lib/api/ops"
import { hasRole, initAuth } from "@/lib/auth/auth-store"
import {
  useDltList,
  useDltOpenCounts,
  useOpsEventsCatalog,
  useOutboxDeadCounts,
  useOutboxList,
} from "@/lib/queries/use-ops"
import {
  type DeadLetterRecord,
  type DltStatus,
  DltStatusLabels,
  type OpsServiceEntry,
  type OutboxRecord,
  type OutboxStatus,
  OutboxStatusLabels,
  shortExceptionClass,
} from "@/lib/schemas/ops"
import { paginationSearchSchema } from "@/lib/search"
import { cn, formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, redirect } from "@tanstack/react-router"
import { RefreshCwIcon, SearchIcon, XIcon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const opsEventsSearchSchema = paginationSearchSchema.extend({
  tab: z.enum(["dlt", "outbox"]).optional(),
  service: z.string().optional(),
  status: z.string().optional(),
  topic: z.string().optional(),
})

type OpsEventsSearch = z.infer<typeof opsEventsSearchSchema>

export const Route = createFileRoute("/_authed/ops/events/")({
  validateSearch: opsEventsSearchSchema,
  beforeLoad: async () => {
    const user = await initAuth()
    if (!hasRole("ADMIN", user)) {
      throw redirect({ to: "/403" })
    }
  },
  component: OpsEventsPage,
})

const DLT_STATUS_FILTERS: { label: string; value?: DltStatus }[] = [
  { label: "全部" },
  { label: "待处理", value: "OPEN" },
  { label: "已重放", value: "REPLAYED" },
  { label: "已忽略", value: "IGNORED" },
]

const OUTBOX_STATUS_FILTERS: { label: string; value?: OutboxStatus }[] = [
  { label: "全部" },
  { label: "待投递", value: "PENDING" },
  { label: "已发送", value: "SENT" },
  { label: "已死信", value: "DEAD" },
]

function resolveService(
  services: readonly OpsServiceEntry[],
  raw: string | undefined,
): string | undefined {
  const matched = services.find((s) => s.code === raw)
  return matched ? matched.code : services[0]?.code
}

function formatOpsError(error: Error | null): Error | null {
  if (!error) return null
  if (error instanceof ApiError && error.code === 404) {
    return new Error("当前服务未启用数据库持久化归档（需以 db profile 启动）")
  }
  return error
}

function OpsEventsPage() {
  const search = Route.useSearch()
  const navigate = Route.useNavigate()
  const queryClient = useQueryClient()

  const activeTab = search.tab ?? "dlt"
  const catalogQuery = useOpsEventsCatalog(true)
  const dltServices = catalogQuery.data?.dltServices ?? []
  const outboxServices = catalogQuery.data?.outboxServices ?? []

  const activeDltService = resolveService(dltServices, search.service)
  const activeOutboxService = resolveService(outboxServices, search.service)

  const dltStatusIdx = Math.max(
    0,
    DLT_STATUS_FILTERS.findIndex((f) => f.value === search.status),
  )
  const activeDltStatus = DLT_STATUS_FILTERS[dltStatusIdx]?.value

  const outboxStatusIdx = Math.max(
    0,
    OUTBOX_STATUS_FILTERS.findIndex((f) => f.value === search.status),
  )
  const activeOutboxStatus = OUTBOX_STATUS_FILTERS[outboxStatusIdx]?.value

  const appliedTopic = search.topic ?? ""
  const [topicInput, setTopicInput] = useState(appliedTopic)

  useEffect(() => {
    setTopicInput(appliedTopic)
  }, [appliedTopic])

  const dltCounts = useDltOpenCounts(dltServices, catalogQuery.isSuccess)
  const outboxCounts = useOutboxDeadCounts(outboxServices, catalogQuery.isSuccess)

  const dltQuery = useDltList(
    activeDltService,
    activeDltStatus,
    appliedTopic,
    activeTab === "dlt" && Boolean(activeDltService),
  )
  const outboxQuery = useOutboxList(
    activeOutboxService,
    activeOutboxStatus,
    appliedTopic,
    activeTab === "outbox" && Boolean(activeOutboxService),
  )

  const [selectedIds, setSelectedIds] = useState<number[]>([])
  const [detailDlt, setDetailDlt] = useState<DeadLetterRecord | null>(null)
  const [ignoreTarget, setIgnoreTarget] = useState<DeadLetterRecord | null>(null)
  const [replayConfirmTarget, setReplayConfirmTarget] = useState<DeadLetterRecord | null>(null)
  const [detailOutbox, setDetailOutbox] = useState<OutboxRecord | null>(null)
  const [pendingAction, setPendingAction] = useState<string | null>(null)

  const currentDltMeta = dltServices.find((s) => s.code === activeDltService)
  const currentOutboxMeta = outboxServices.find((s) => s.code === activeOutboxService)
  const knownTopics =
    activeTab === "dlt" ? (currentDltMeta?.topics ?? []) : (currentOutboxMeta?.topics ?? [])

  const totalOpenDlt = Object.values(dltCounts.counts).reduce<number>(
    (acc, val) => acc + (val ?? 0),
    0,
  )
  const totalDeadOutbox = Object.values(outboxCounts.counts).reduce<number>(
    (acc, val) => acc + (val ?? 0),
    0,
  )

  // 切换服务/状态/Topic/分页或数据更新时清理失效勾选项
  const currentDltRows = dltQuery.content ?? []
  const selectableIdsOnPage = useMemo(
    () => currentDltRows.filter((r) => r.status !== "IGNORED").map((r) => r.id),
    [currentDltRows],
  )

  useEffect(() => {
    const validSet = new Set(selectableIdsOnPage)
    setSelectedIds((prev) => {
      const next = prev.filter((id) => validSet.has(id))
      return next.length === prev.length ? prev : next
    })
  }, [selectableIdsOnPage])

  const allSelectedOnPage =
    selectableIdsOnPage.length > 0 && selectableIdsOnPage.every((id) => selectedIds.includes(id))
  const someSelectedOnPage = !allSelectedOnPage && selectedIds.length > 0

  function updateSearch(patch: Partial<OpsEventsSearch>) {
    setSelectedIds([])
    navigate({
      to: ".",
      search: (prev: OpsEventsSearch) => {
        const next: OpsEventsSearch = {
          ...prev,
          ...patch,
          page: undefined,
        }
        if (next.tab === "dlt") next.tab = undefined
        if (!next.status) next.status = undefined
        if (!next.topic) next.topic = undefined
        return next
      },
    })
  }

  async function refreshOps() {
    await queryClient.invalidateQueries({ queryKey: ["ops"] })
  }

  function toggleRowSelection(id: number, checked: boolean) {
    setSelectedIds((prev) => (checked ? [...new Set([...prev, id])] : prev.filter((x) => x !== id)))
  }

  function toggleSelectAll(checked: boolean) {
    setSelectedIds(checked ? selectableIdsOnPage : [])
  }

  async function handleReplaySingle(record: DeadLetterRecord) {
    if (!activeDltService) return
    setPendingAction(`replay:${record.id}`)
    try {
      const updated = await replayDltEvent(activeDltService, record.id)
      toast.success(`死信 #${record.id} 已重放至 ${record.originalTopic}`)
      if (detailDlt?.id === record.id) {
        setDetailDlt(updated)
      }
      setReplayConfirmTarget(null)
      await refreshOps()
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "死信重放失败")
    } finally {
      setPendingAction(null)
    }
  }

  async function handleReplayBatch() {
    if (!activeDltService || selectedIds.length === 0) return
    setPendingAction("replay-batch")
    try {
      const result = await replayDltBatch(activeDltService, selectedIds)
      if (result.failed === 0) {
        toast.success(`批量重放完成：成功 ${result.succeeded} 条`)
      } else {
        const detail = result.failures.map((f) => `#${f.id}: ${f.reason}`).join("；")
        toast.warning(
          `批量重放部分完成：成功 ${result.succeeded} 条，失败 ${result.failed} 条（${detail}）`,
        )
      }
      setSelectedIds([])
      await refreshOps()
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "批量重放失败")
    } finally {
      setPendingAction(null)
    }
  }

  async function handleIgnoreConfirm(note: string) {
    if (!activeDltService || !ignoreTarget) return
    const target = ignoreTarget
    setPendingAction(`ignore:${target.id}`)
    try {
      const updated = await ignoreDltEvent(activeDltService, target.id, note)
      toast.success(`死信 #${target.id} 已标记为已忽略`)
      if (detailDlt?.id === target.id) {
        setDetailDlt(updated)
      }
      setIgnoreTarget(null)
      await refreshOps()
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "忽略死信失败")
    } finally {
      setPendingAction(null)
    }
  }

  async function handleRetryOutbox(record: OutboxRecord) {
    if (!activeOutboxService) return
    setPendingAction(`retry:${record.id}`)
    try {
      const updated = await retryOutboxEvent(activeOutboxService, record.id)
      toast.success(`Outbox #${record.id} 已重置为待投递并唤醒后台调度`)
      if (detailOutbox?.id === record.id) {
        setDetailOutbox(updated)
      }
      await refreshOps()
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "Outbox 重试失败")
    } finally {
      setPendingAction(null)
    }
  }

  function handleTopicSubmit(e: React.FormEvent) {
    e.preventDefault()
    updateSearch({ topic: topicInput.trim() || undefined })
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="事件与死信运维"
        actions={
          <Button size="sm" variant="outline" className="rounded-lg" onClick={() => refreshOps()}>
            <RefreshCwIcon className="mr-1.5 size-3.5" />
            刷新
          </Button>
        }
      />

      {/* 顶部模式切换 */}
      <div className="border-b2-line flex items-center gap-2 border-b pb-3">
        <button
          type="button"
          onClick={() =>
            updateSearch({
              tab: "dlt",
              service: dltServices[0]?.code,
              status: undefined,
              topic: undefined,
            })
          }
          className={cn(
            "inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition-colors",
            activeTab === "dlt"
              ? "bg-primary text-primary-foreground shadow-xs"
              : "text-muted-foreground hover:bg-muted hover:text-foreground",
          )}
        >
          <span>死信队列 (DLT)</span>
          {totalOpenDlt > 0 ? (
            <Badge className="bg-red-500 text-white hover:bg-red-500">{totalOpenDlt}</Badge>
          ) : null}
        </button>
        <button
          type="button"
          onClick={() =>
            updateSearch({
              tab: "outbox",
              service: outboxServices[0]?.code,
              status: undefined,
              topic: undefined,
            })
          }
          className={cn(
            "inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition-colors",
            activeTab === "outbox"
              ? "bg-primary text-primary-foreground shadow-xs"
              : "text-muted-foreground hover:bg-muted hover:text-foreground",
          )}
        >
          <span>发件箱 (Outbox)</span>
          {totalDeadOutbox > 0 ? (
            <Badge className="bg-red-500 text-white hover:bg-red-500">{totalDeadOutbox}</Badge>
          ) : null}
        </button>
      </div>

      {/* 按微服务选择 */}
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-muted-foreground text-xs font-medium">目标服务：</span>
        {catalogQuery.isLoading ? (
          <span className="text-muted-foreground text-xs">正在加载运维服务清单…</span>
        ) : catalogQuery.isError ? (
          <div className="flex items-center gap-2 rounded-lg border border-red-200 bg-red-50/70 px-3 py-1.5 text-xs text-red-700">
            <span>
              加载运维服务清单失败：
              {catalogQuery.error instanceof Error ? catalogQuery.error.message : "未知错误"}
            </span>
            <Button
              type="button"
              size="sm"
              variant="outline"
              className="h-6 bg-white px-2 text-xs"
              onClick={() => catalogQuery.refetch()}
            >
              重试
            </Button>
          </div>
        ) : activeTab === "dlt" ? (
          dltServices.length === 0 ? (
            <span className="text-muted-foreground text-xs">
              当前暂无已启用该能力的服务（需以 db profile 启动）
            </span>
          ) : (
            dltServices.map((svc) => {
              const selected = svc.code === activeDltService
              const count = dltCounts.counts[svc.code] ?? null
              return (
                <button
                  key={svc.code}
                  type="button"
                  onClick={() => updateSearch({ service: svc.code, topic: undefined })}
                  className={cn(
                    "inline-flex items-center gap-2 rounded-lg border px-3 py-1.5 text-xs transition-colors",
                    selected
                      ? "border-primary bg-primary/10 text-primary font-semibold"
                      : "text-muted-foreground hover:text-foreground",
                  )}
                >
                  <span>{svc.label}</span>
                  <span className="font-mono text-[11px] opacity-80">({svc.code})</span>
                  {count !== null && count > 0 ? (
                    <Badge className="bg-red-50 px-1.5 py-0 text-[11px] text-red-700 hover:bg-red-50">
                      {count} OPEN
                    </Badge>
                  ) : null}
                </button>
              )
            })
          )
        ) : outboxServices.length === 0 ? (
          <span className="text-muted-foreground text-xs">
            当前暂无已启用该能力的服务（需以 db profile 启动）
          </span>
        ) : (
          outboxServices.map((svc) => {
            const selected = svc.code === activeOutboxService
            const count = outboxCounts.counts[svc.code] ?? null
            return (
              <button
                key={svc.code}
                type="button"
                onClick={() => updateSearch({ service: svc.code, topic: undefined })}
                className={cn(
                  "inline-flex items-center gap-2 rounded-lg border px-3 py-1.5 text-xs transition-colors",
                  selected
                    ? "border-primary bg-primary/10 text-primary font-semibold"
                    : "text-muted-foreground hover:text-foreground",
                )}
              >
                <span>{svc.label}</span>
                <span className="font-mono text-[11px] opacity-80">({svc.code})</span>
                {count !== null && count > 0 ? (
                  <Badge className="bg-red-50 px-1.5 py-0 text-[11px] text-red-700 hover:bg-red-50">
                    {count} DEAD
                  </Badge>
                ) : null}
              </button>
            )
          })
        )}
      </div>

      {/* 状态筛选 + Topic 搜索 */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        {activeTab === "dlt" ? (
          <FilterChips
            items={DLT_STATUS_FILTERS.map((f) => f.label)}
            active={dltStatusIdx}
            onChange={(i) => updateSearch({ status: DLT_STATUS_FILTERS[i]?.value })}
          />
        ) : (
          <FilterChips
            items={OUTBOX_STATUS_FILTERS.map((f) => f.label)}
            active={outboxStatusIdx}
            onChange={(i) => updateSearch({ status: OUTBOX_STATUS_FILTERS[i]?.value })}
          />
        )}

        <form onSubmit={handleTopicSubmit} className="flex items-center gap-2">
          <div className="relative w-72">
            <SearchIcon className="text-muted-foreground pointer-events-none absolute top-2.5 left-2.5 size-4" />
            <Input
              list="ops-known-topics"
              value={topicInput}
              onChange={(e) => setTopicInput(e.target.value)}
              placeholder="按原始 Topic 过滤…"
              className="h-9 pr-8 pl-8 font-mono text-xs"
            />
            <datalist id="ops-known-topics">
              {knownTopics.map((t) => (
                <option key={t} value={t} />
              ))}
            </datalist>
            {topicInput ? (
              <button
                type="button"
                aria-label="清空 Topic"
                onClick={() => {
                  setTopicInput("")
                  if (appliedTopic) {
                    updateSearch({ topic: undefined })
                  }
                }}
                className="text-muted-foreground hover:text-foreground absolute top-2.5 right-2.5"
              >
                <XIcon className="size-4" />
              </button>
            ) : null}
          </div>
          <Button type="submit" size="sm" variant="outline" className="h-9 rounded-lg">
            筛选
          </Button>
        </form>
      </div>

      {activeTab === "dlt" ? (
        <>
          {selectedIds.length > 0 ? (
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-blue-200 bg-blue-50/70 px-4 py-2.5 text-xs">
              <span className="font-medium text-blue-900">
                已选择 <span className="font-mono font-bold">{selectedIds.length}</span>{" "}
                条可重放死信记录
              </span>
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="h-7 bg-white px-2.5 text-xs"
                  onClick={() => setSelectedIds([])}
                >
                  清空选择
                </Button>
                <ConfirmActionButton
                  label={`批量重放 (${selectedIds.length})`}
                  variant="outline"
                  pending={pendingAction === "replay-batch"}
                  confirmTitle={`确认批量重放选中的 ${selectedIds.length} 条死信？`}
                  confirmDescription="系统将剥离历史 kafka_dlt-* 异常头，并将原始消息依次重新投递回原 Topic。请确认下游故障根因已修复。"
                  confirmLabel="确认批量重放"
                  onConfirm={handleReplayBatch}
                  className="border-primary text-primary hover:bg-primary/10 h-7 bg-white px-3 text-xs"
                />
              </div>
            </div>
          ) : null}

          <B2Table<DeadLetterRecord>
            columns={[
              {
                key: "select",
                header: (
                  <Checkbox
                    aria-label="全选当前页可重放死信"
                    checked={
                      allSelectedOnPage ? true : someSelectedOnPage ? "indeterminate" : false
                    }
                    disabled={selectableIdsOnPage.length === 0}
                    onCheckedChange={(v) => toggleSelectAll(v === true)}
                  />
                ),
                className: "w-10",
                cell: (r) => (
                  <Checkbox
                    aria-label={`选择死信 ${r.id}`}
                    disabled={r.status === "IGNORED"}
                    checked={selectedIds.includes(r.id)}
                    onCheckedChange={(v) => toggleRowSelection(r.id, v === true)}
                  />
                ),
              },
              {
                key: "id",
                header: "ID",
                cell: (r) => (
                  <button
                    type="button"
                    onClick={() => setDetailDlt(r)}
                    className="text-primary font-mono text-xs font-semibold hover:underline"
                  >
                    #{r.id}
                  </button>
                ),
              },
              {
                key: "topicAndKey",
                header: "原始 Topic / Key",
                cell: (r) => (
                  <div className="space-y-0.5">
                    <div className="font-mono text-xs font-medium">{r.originalTopic}</div>
                    <div className="text-muted-foreground font-mono text-[11px]">
                      Key: {r.eventKey ?? "—"} · P{r.originalPartition}@{r.originalOffset}
                    </div>
                  </div>
                ),
              },
              {
                key: "status",
                header: "状态",
                cell: (r) => <B2Badge status={r.status} labels={DltStatusLabels} />,
              },
              {
                key: "exception",
                header: "异常摘要",
                className: "max-w-72",
                cell: (r) => (
                  <div className="space-y-0.5">
                    <div className="font-mono text-xs font-medium text-red-700">
                      {shortExceptionClass(r.exceptionClass)}
                    </div>
                    <div
                      title={r.exceptionMessage ?? ""}
                      className="text-muted-foreground truncate text-xs"
                    >
                      {r.exceptionMessage || "—"}
                    </div>
                  </div>
                ),
              },
              {
                key: "replayCount",
                header: "重放",
                cell: (r) => <span className="font-mono text-xs">{r.replayCount} 次</span>,
              },
              {
                key: "createdAt",
                header: "归档时间",
                cell: (r) => (
                  <span className="text-muted-foreground font-mono text-xs whitespace-nowrap">
                    {formatDateTime(r.createdAt)}
                  </span>
                ),
              },
              {
                key: "actions",
                header: "操作",
                cell: (r) => {
                  const isIgnored = r.status === "IGNORED"
                  const replayBusy = pendingAction === `replay:${r.id}`
                  const ignoreBusy = pendingAction === `ignore:${r.id}`

                  return (
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        className="h-7 rounded-md px-2 text-xs"
                        onClick={() => setDetailDlt(r)}
                      >
                        详情
                      </Button>
                      <ConfirmActionButton
                        label="重放"
                        variant="outline"
                        pending={replayBusy}
                        disabled={isIgnored || ignoreBusy}
                        confirmTitle={`确认重放死信 #${r.id}（${r.originalTopic}）？`}
                        confirmDescription={
                          r.originalTopic === "ShipmentCompleted"
                            ? "注意：ShipmentCompleted 同时被 waves-inventory 与 waves-transfer 订阅（两端已具备幂等守卫）。系统将剥离 kafka_dlt-* 头并重投回原 Topic，请确认根因已修复。"
                            : "系统将剥离历史 kafka_dlt-* 异常头并将原始消息重投回原 Topic，请确认触发死信的根因已修复。"
                        }
                        confirmLabel="确认重放"
                        onConfirm={() => handleReplaySingle(r)}
                        className="border-primary text-primary hover:bg-primary/10 h-7 px-2 text-xs"
                      />
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        disabled={isIgnored || replayBusy || ignoreBusy}
                        className="h-7 rounded-md px-2 text-xs"
                        onClick={() => setIgnoreTarget(r)}
                      >
                        忽略
                      </Button>
                    </div>
                  )
                },
              },
            ]}
            data={currentDltRows}
            loading={catalogQuery.isLoading || dltQuery.isLoading}
            error={formatOpsError(dltQuery.error as Error | null)}
            pagination={dltQuery.pagination}
            rowKey={(r) => String(r.id)}
            emptyText={
              catalogQuery.isSuccess && dltServices.length === 0
                ? "当前暂无已启用 DLT 死信归档的服务"
                : "暂无符合条件的死信记录"
            }
          />
        </>
      ) : (
        <B2Table<OutboxRecord>
          columns={[
            {
              key: "id",
              header: "ID",
              cell: (r) => (
                <button
                  type="button"
                  onClick={() => setDetailOutbox(r)}
                  className="text-primary font-mono text-xs font-semibold hover:underline"
                >
                  #{r.id}
                </button>
              ),
            },
            {
              key: "topicAndKey",
              header: "Topic / Key",
              cell: (r) => (
                <div className="space-y-0.5">
                  <div className="font-mono text-xs font-medium">{r.topic}</div>
                  <div className="text-muted-foreground font-mono text-[11px]">
                    Key: {r.eventKey} · EventId: {r.eventId}
                  </div>
                </div>
              ),
            },
            {
              key: "status",
              header: "状态",
              cell: (r) => <B2Badge status={r.status} labels={OutboxStatusLabels} />,
            },
            {
              key: "retry",
              header: "重试 / 下次投递",
              cell: (r) => (
                <div className="space-y-0.5 font-mono text-xs">
                  <div>{r.retryCount} 次</div>
                  <div className="text-muted-foreground text-[11px]">
                    {formatDateTime(r.nextRetryAt)}
                  </div>
                </div>
              ),
            },
            {
              key: "lastError",
              header: "最近错误",
              className: "max-w-72",
              cell: (r) => (
                <span
                  title={r.lastError ?? ""}
                  className="text-muted-foreground block truncate text-xs"
                >
                  {r.lastError || "—"}
                </span>
              ),
            },
            {
              key: "timestamps",
              header: "创建 / 发送时间",
              cell: (r) => (
                <div className="text-muted-foreground space-y-0.5 font-mono text-xs whitespace-nowrap">
                  <div>创：{formatDateTime(r.createdAt)}</div>
                  <div>发：{formatDateTime(r.sentAt)}</div>
                </div>
              ),
            },
            {
              key: "actions",
              header: "操作",
              cell: (r) => {
                const retryBusy = pendingAction === `retry:${r.id}`
                return (
                  <div className="flex items-center gap-1.5">
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={() => setDetailOutbox(r)}
                    >
                      详情
                    </Button>
                    <ConfirmActionButton
                      label="重试"
                      variant="outline"
                      pending={retryBusy}
                      disabled={r.status !== "DEAD"}
                      confirmTitle={`确认重试 DEAD Outbox 记录 #${r.id}？`}
                      confirmDescription="系统将把该记录状态重置为 PENDING 并唤醒 OutboxRelay 立即重新投递。"
                      confirmLabel="确认重试"
                      onConfirm={() => handleRetryOutbox(r)}
                      className="border-primary text-primary hover:bg-primary/10 h-7 px-2 text-xs"
                    />
                  </div>
                )
              },
            },
          ]}
          data={outboxQuery.content ?? []}
          loading={catalogQuery.isLoading || outboxQuery.isLoading}
          error={formatOpsError(outboxQuery.error as Error | null)}
          pagination={outboxQuery.pagination}
          rowKey={(r) => String(r.id)}
          emptyText={
            catalogQuery.isSuccess && outboxServices.length === 0
              ? "当前暂无已启用 Outbox 发件箱的服务"
              : "暂无符合条件的 Outbox 记录"
          }
        />
      )}

      <DltDetailSheet
        record={detailDlt}
        open={detailDlt !== null}
        onOpenChange={(o) => !o && setDetailDlt(null)}
        replayPending={detailDlt !== null && pendingAction === `replay:${detailDlt.id}`}
        ignorePending={detailDlt !== null && pendingAction === `ignore:${detailDlt.id}`}
        onReplay={(rec) => setReplayConfirmTarget(rec)}
        onIgnore={(rec) => setIgnoreTarget(rec)}
      />

      <Dialog
        open={replayConfirmTarget !== null}
        onOpenChange={(o) =>
          !(replayConfirmTarget && pendingAction === `replay:${replayConfirmTarget.id}`) &&
          !o &&
          setReplayConfirmTarget(null)
        }
      >
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>
              确认重放死信 #{replayConfirmTarget?.id}（{replayConfirmTarget?.originalTopic}）？
            </DialogTitle>
            <DialogDescription>
              {replayConfirmTarget?.originalTopic === "ShipmentCompleted"
                ? "注意：ShipmentCompleted 同时被 waves-inventory 与 waves-transfer 订阅（两端已具备幂等守卫）。系统将剥离 kafka_dlt-* 头并重投回原 Topic，请确认根因已修复。"
                : "系统将剥离历史 kafka_dlt-* 异常头并将原始消息重投回原 Topic，请确认触发死信的根因已修复。"}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={
                replayConfirmTarget !== null && pendingAction === `replay:${replayConfirmTarget.id}`
              }
              onClick={() => setReplayConfirmTarget(null)}
            >
              取消
            </Button>
            <Button
              type="button"
              disabled={
                replayConfirmTarget === null || pendingAction === `replay:${replayConfirmTarget.id}`
              }
              onClick={() => replayConfirmTarget && handleReplaySingle(replayConfirmTarget)}
            >
              {replayConfirmTarget && pendingAction === `replay:${replayConfirmTarget.id}`
                ? "重放中…"
                : "确认重放"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <IgnoreDltDialog
        record={ignoreTarget}
        open={ignoreTarget !== null}
        onOpenChange={(o) => !o && setIgnoreTarget(null)}
        pending={ignoreTarget !== null && pendingAction === `ignore:${ignoreTarget.id}`}
        onConfirm={handleIgnoreConfirm}
      />

      <OutboxDetailSheet
        record={detailOutbox}
        open={detailOutbox !== null}
        onOpenChange={(o) => !o && setDetailOutbox(null)}
        retryPending={detailOutbox !== null && pendingAction === `retry:${detailOutbox.id}`}
        onRetry={handleRetryOutbox}
      />
    </div>
  )
}
