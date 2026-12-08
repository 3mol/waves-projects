import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { B2Badge, B2ErrorCard, B2PageHeader, B2Table, SectionTitle } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import {
  useInventoryReportRecords,
  useInventoryReportStates,
  useMockPlatformStocks,
  useSyncStatus,
  useTriggerPlatformSync,
} from "@/lib/queries/use-sync"
import { SalesPlatformLabels } from "@/lib/schemas/common"
import {
  type InventoryReportRecordResponse,
  type InventoryReportStateResponse,
  type InventoryReportStatus,
  InventoryReportStatusLabels,
  type MockPlatformStockResponse,
  SYNC_PLATFORMS,
  type SalesPlatform,
  type SyncSnapshot,
} from "@/lib/schemas/sync"
import { paginationSearchSchema } from "@/lib/search"
import { cn, formatDateTime } from "@/lib/utils"
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router"
import { Loader2Icon, PlayIcon, RefreshCwIcon, SearchIcon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const orderSyncSearchSchema = paginationSearchSchema.extend({
  tab: z.enum(["orders", "inventory-reports"]).optional(),
  shopCode: z.string().optional(),
  platformSku: z.string().optional(),
  status: z.string().optional(),
})

export const Route = createFileRoute("/_authed/orders/sync/")({
  validateSearch: orderSyncSearchSchema,
  component: OrderSyncPage,
})

interface TriggerLogEntry {
  id: string
  triggeredAt: string
  platform: SalesPlatform
  published: number | null
  status: "SUCCESS" | "PENDING" | "FAILED"
  note: string
}

const SYNC_CARD_BADGE_LABELS: Record<string, string> = {
  ACTIVE: "运行中",
  EXCEPTION: "存在失败",
  PENDING: "待调度 / 未启用",
}

const TRIGGER_LOG_LABELS: Record<string, string> = {
  SUCCESS: "投递成功",
  PENDING: "无新订单",
  FAILED: "触发失败",
}

function formatDateTimeWithSeconds(iso: string | null | undefined): string {
  if (!iso) return "—"
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  })
}

function OrderSyncPage() {
  const search = Route.useSearch()
  const navigate = useNavigate()
  const activeTab = search.tab ?? "orders"

  const [autoRefresh, setAutoRefresh] = useState(true)
  const [triggerLogs, setTriggerLogs] = useState<TriggerLogEntry[]>([])

  const [shopInput, setShopInput] = useState(search.shopCode ?? "")
  const [platformSkuInput, setPlatformSkuInput] = useState(search.platformSku ?? "")
  const [statusInput, setStatusInput] = useState(search.status ?? "")
  const [statePage, setStatePage] = useState(0)
  const [stateSize, setStateSize] = useState(10)

  const statusQuery = useSyncStatus(autoRefresh && activeTab === "orders")
  const triggerMutation = useTriggerPlatformSync()
  const triggeringPlatform = triggerMutation.isPending ? triggerMutation.variables : undefined

  const reportStatesQuery = useInventoryReportStates(
    statePage,
    stateSize,
    {
      shopCode: search.shopCode,
      platformSku: search.platformSku,
    },
    activeTab === "inventory-reports",
  )

  const parsedRecordStatus =
    search.status === "SUCCESS" ||
    search.status === "FAILED" ||
    search.status === "SKIPPED_STALE" ||
    search.status === "SKIPPED_UNSUPPORTED"
      ? (search.status as InventoryReportStatus)
      : undefined

  const reportRecordsQuery = useInventoryReportRecords(
    {
      shopCode: search.shopCode,
      platformSku: search.platformSku,
      status: parsedRecordStatus,
    },
    activeTab === "inventory-reports",
  )

  const mockStockQuery = useMockPlatformStocks(
    {
      shopCode: search.shopCode,
      platformSku: search.platformSku,
    },
    activeTab === "inventory-reports",
  )

  const statusMap = statusQuery.data ?? {}
  const orderedPlatforms = [...SYNC_PLATFORMS].sort((a, b) => {
    const hasA = Boolean(statusMap[a])
    const hasB = Boolean(statusMap[b])
    if (hasA === hasB) return 0
    return hasA ? -1 : 1
  })

  function updateSearch(patch: Partial<z.infer<typeof orderSyncSearchSchema>>) {
    setStatePage(0)
    void navigate({
      to: ".",
      search: (prev) => ({
        ...prev,
        ...patch,
        page: undefined,
      }),
    })
  }

  function refreshCurrentTab() {
    if (activeTab === "orders") {
      void statusQuery.refetch()
    } else {
      void Promise.all([reportStatesQuery.refetch(), mockStockQuery.refetch()])
    }
  }

  async function handleTrigger(platform: SalesPlatform) {
    const label = SalesPlatformLabels[platform] ?? platform
    const triggeredAt = new Date().toISOString()
    try {
      const published = await triggerMutation.mutateAsync(platform)
      const status: TriggerLogEntry["status"] = published > 0 ? "SUCCESS" : "PENDING"
      const note = published > 0 ? "已成功拉取并投递至 Kafka" : "本轮无新订单或未启用该平台同步器"
      if (published > 0) {
        toast.success(`已触发 ${label} 同步，成功投递 ${published} 笔订单`)
      } else {
        toast.info(`已触发 ${label} 同步，本轮投递 0 笔订单（暂无新单或未启用该平台同步器）`)
      }
      setTriggerLogs((prev) =>
        [
          {
            id: `${triggeredAt}-${platform}-${Math.random().toString(36).slice(2, 7)}`,
            triggeredAt,
            platform,
            published,
            status,
            note,
          },
          ...prev,
        ].slice(0, 20),
      )
    } catch (err) {
      const message = err instanceof Error ? err.message : "手动触发失败"
      toast.error(`${label} 同步失败：${message}`)
      setTriggerLogs((prev) =>
        [
          {
            id: `${triggeredAt}-${platform}-${Math.random().toString(36).slice(2, 7)}`,
            triggeredAt,
            platform,
            published: null,
            status: "FAILED" as const,
            note: message,
          },
          ...prev,
        ].slice(0, 20),
      )
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="平台双向同步控制台"
        actions={
          <>
            {activeTab === "orders" && (
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setAutoRefresh((v) => !v)}
              >
                <span
                  className={cn(
                    "mr-1.5 inline-block size-2 rounded-full",
                    autoRefresh ? "bg-emerald-500" : "bg-muted-foreground/40",
                  )}
                />
                {autoRefresh ? "自动刷新（5s）" : "自动刷新：关"}
              </Button>
            )}
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              disabled={statusQuery.isFetching || reportStatesQuery.isFetching}
              onClick={refreshCurrentTab}
            >
              <RefreshCwIcon
                className={cn(
                  "mr-1.5 size-3.5",
                  (statusQuery.isFetching || reportStatesQuery.isFetching) && "animate-spin",
                )}
              />
              刷新状态
            </Button>
            <Button size="sm" variant="outline" className="rounded-lg" asChild>
              <Link to="/orders/sales-orders">查看销售订单</Link>
            </Button>
            <Button size="sm" variant="outline" className="rounded-lg" asChild>
              <Link to="/inventory/channel-stock">渠道库存监控</Link>
            </Button>
          </>
        }
      />

      {/* 双 Tab 切换 */}
      <div className="border-b2-line flex items-center gap-2 border-b pb-3">
        <button
          type="button"
          onClick={() => updateSearch({ tab: "orders" })}
          className={cn(
            "rounded-lg px-3 py-1.5 text-sm font-medium transition-colors",
            activeTab === "orders"
              ? "bg-primary text-primary-foreground shadow-xs"
              : "text-muted-foreground hover:bg-muted hover:text-foreground",
          )}
        >
          订单拉取同步
        </button>
        <button
          type="button"
          onClick={() => updateSearch({ tab: "inventory-reports" })}
          className={cn(
            "rounded-lg px-3 py-1.5 text-sm font-medium transition-colors",
            activeTab === "inventory-reports"
              ? "bg-primary text-primary-foreground shadow-xs"
              : "text-muted-foreground hover:bg-muted hover:text-foreground",
          )}
        >
          可售库存上报台账
        </button>
      </div>

      {/* Tab 1 · 订单拉取同步 */}
      {activeTab === "orders" && (
        <>
          {statusQuery.isLoading ? (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
              {Array.from({ length: 3 }).map((_, i) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: 骨架占位卡片
                <div key={i} className="rounded-xl border bg-card p-5 space-y-4">
                  <div className="bg-muted h-5 w-1/2 animate-pulse rounded" />
                  <div className="bg-muted h-16 animate-pulse rounded-lg" />
                  <div className="bg-muted h-8 w-full animate-pulse rounded" />
                </div>
              ))}
            </div>
          ) : statusQuery.error ? (
            <B2ErrorCard
              message={
                statusQuery.error instanceof Error
                  ? statusQuery.error.message
                  : "加载平台同步状态失败"
              }
            />
          ) : (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
              {orderedPlatforms.map((platform) => (
                <PlatformSyncCard
                  key={platform}
                  platform={platform}
                  snapshot={statusMap[platform]}
                  busy={triggerMutation.isPending}
                  triggering={triggeringPlatform === platform}
                  onTrigger={() => handleTrigger(platform)}
                />
              ))}
            </div>
          )}

          <div>
            <SectionTitle note="当前会话内手动触发记录；投递至 Kafka 后由订单服务异步消费生成销售订单">
              手动触发记录
            </SectionTitle>
            <B2Table<TriggerLogEntry>
              columns={[
                {
                  key: "triggeredAt",
                  header: "触发时间",
                  cell: (row) => (
                    <span className="whitespace-nowrap font-mono text-xs">
                      {formatDateTimeWithSeconds(row.triggeredAt)}
                    </span>
                  ),
                },
                {
                  key: "platform",
                  header: "销售平台",
                  cell: (row) => (
                    <div className="flex items-center gap-2">
                      <span className="text-sm font-medium">
                        {SalesPlatformLabels[row.platform] ?? row.platform}
                      </span>
                      <span className="text-muted-foreground font-mono text-xs">
                        {row.platform}
                      </span>
                    </div>
                  ),
                },
                {
                  key: "status",
                  header: "执行结果",
                  cell: (row) => <B2Badge status={row.status} labels={TRIGGER_LOG_LABELS} />,
                },
                {
                  key: "published",
                  header: "投递订单数",
                  className: "text-right",
                  cell: (row) => (
                    <span className="font-mono text-xs">
                      {row.published !== null ? row.published : "—"}
                    </span>
                  ),
                },
                {
                  key: "note",
                  header: "结果说明",
                  cell: (row) => <span className="text-muted-foreground text-xs">{row.note}</span>,
                },
              ]}
              data={triggerLogs}
              rowKey={(row) => row.id}
              emptyText="点击上方平台卡片中的「触发一轮拉单」可立即拉取并投递订单"
            />
          </div>
        </>
      )}

      {/* Tab 2 · 可售库存上报 */}
      {activeTab === "inventory-reports" && (
        <div className="space-y-5">
          <form
            className="flex flex-wrap items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({
                shopCode: shopInput.trim().toUpperCase() || undefined,
                platformSku: platformSkuInput.trim() || undefined,
                status: statusInput || undefined,
              })
            }}
          >
            <Input
              className="w-40"
              value={shopInput}
              onChange={(e) => setShopInput(e.target.value)}
              placeholder="店铺编码"
            />
            <Input
              className="w-44"
              value={platformSkuInput}
              onChange={(e) => setPlatformSkuInput(e.target.value)}
              placeholder="平台 SKU"
            />
            <select
              className="h-9 rounded-md border bg-background px-3 text-sm"
              value={statusInput}
              onChange={(e) => setStatusInput(e.target.value)}
            >
              <option value="">全部上报状态</option>
              <option value="SUCCESS">上报成功</option>
              <option value="SKIPPED_STALE">过期跳过</option>
              <option value="SKIPPED_UNSUPPORTED">未启用适配器</option>
              <option value="FAILED">上报失败</option>
            </select>
            <Button type="submit" size="sm" variant="outline">
              <SearchIcon className="mr-1.5 size-3.5" />
              筛选
            </Button>
          </form>

          <div>
            <SectionTitle note="严格保持各 (shopCode, platformSku) 单调版本号水位，拒绝过期回放覆盖">
              平台最新上报状态水位
            </SectionTitle>
            <B2Table<InventoryReportStateResponse>
              columns={[
                {
                  key: "shopCode",
                  header: "店铺",
                  cell: (r) => <span className="font-mono text-xs font-medium">{r.shopCode}</span>,
                },
                {
                  key: "platformSku",
                  header: "平台 SKU",
                  cell: (r) => <span className="font-mono text-xs">{r.platformSku}</span>,
                },
                {
                  key: "skuCode",
                  header: "产品 SKU",
                  cell: (r) => <DocRef type="sku" code={r.skuCode} />,
                },
                {
                  key: "salesPlatform",
                  header: "平台",
                  cell: (r) => (
                    <span className="text-xs">
                      {SalesPlatformLabels[r.salesPlatform] ?? r.salesPlatform}
                    </span>
                  ),
                },
                {
                  key: "lastAppliedVersion",
                  header: "已应用水位 / 数量",
                  className: "text-right",
                  cell: (r) => (
                    <span className="font-mono text-xs">
                      v{r.lastAppliedVersion} · <strong>{r.lastReportedQty ?? "—"}</strong>
                    </span>
                  ),
                },
                {
                  key: "lastStatus",
                  header: "最新状态",
                  cell: (r) => (
                    <B2Badge status={r.lastStatus} labels={InventoryReportStatusLabels} />
                  ),
                },
                {
                  key: "lastExternalRequestId",
                  header: "外部请求号",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {r.lastExternalRequestId ?? "—"}
                    </span>
                  ),
                },
                {
                  key: "lastReportedAt",
                  header: "最后上报时间",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {r.lastReportedAt ? formatDateTime(r.lastReportedAt) : "—"}
                    </span>
                  ),
                },
              ]}
              data={reportStatesQuery.data?.content ?? []}
              loading={reportStatesQuery.isLoading}
              error={reportStatesQuery.error as Error | null}
              pagination={
                reportStatesQuery.data
                  ? {
                      page: statePage,
                      size: stateSize,
                      total: reportStatesQuery.data.total,
                      onPageChange: setStatePage,
                      onSizeChange: (nextSize) => {
                        setStatePage(0)
                        setStateSize(nextSize)
                      },
                    }
                  : undefined
              }
              rowKey={(r) => `${r.shopCode}:${r.platformSku}`}
              emptyText="暂无平台可售库存上报状态记录"
            />
          </div>

          <div>
            <SectionTitle note="MockInventoryReporter 内存当前已落地的模拟平台侧即时库存">
              Mock 模拟平台实时库存对照
            </SectionTitle>
            <B2Table<MockPlatformStockResponse>
              columns={[
                {
                  key: "shopCode",
                  header: "店铺",
                  cell: (r) => <span className="font-mono text-xs">{r.shopCode}</span>,
                },
                {
                  key: "platformSku",
                  header: "平台 SKU",
                  cell: (r) => <span className="font-mono text-xs">{r.platformSku}</span>,
                },
                {
                  key: "skuCode",
                  header: "产品 SKU",
                  cell: (r) => <DocRef type="sku" code={r.skuCode} />,
                },
                {
                  key: "sellableQty",
                  header: "平台模拟库存",
                  className: "text-right",
                  cell: (r) => (
                    <span className="font-mono text-xs font-semibold text-emerald-700">
                      {r.sellableQty}
                    </span>
                  ),
                },
                {
                  key: "reportVersion",
                  header: "版本",
                  className: "text-right",
                  cell: (r) => <span className="font-mono text-xs">v{r.reportVersion}</span>,
                },
                {
                  key: "externalRequestId",
                  header: "回执单号",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {r.externalRequestId}
                    </span>
                  ),
                },
                {
                  key: "updatedAt",
                  header: "应用时间",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {formatDateTime(r.updatedAt)}
                    </span>
                  ),
                },
              ]}
              data={mockStockQuery.data ?? []}
              loading={mockStockQuery.isLoading}
              error={mockStockQuery.error as Error | null}
              rowKey={(r) => `${r.shopCode}:${r.platformSku}`}
              emptyText="当前 Mock 上报器尚无接收到的库存记录（需开启 Mock 上报或触发一次上报）"
            />
          </div>

          <div>
            <SectionTitle note="含每次上报的适配器回执、强制对账标记与过期跳过说明">
              可售库存上报回执流水
            </SectionTitle>
            <B2Table<InventoryReportRecordResponse>
              columns={[
                {
                  key: "createdAt",
                  header: "上报时间",
                  cell: (r) => (
                    <span className="font-mono text-xs whitespace-nowrap">
                      {r.createdAt ? formatDateTime(r.createdAt) : "—"}
                    </span>
                  ),
                },
                {
                  key: "shopCode",
                  header: "店铺 / 平台 SKU",
                  cell: (r) => (
                    <span className="font-mono text-xs">
                      {r.shopCode} / {r.platformSku}
                    </span>
                  ),
                },
                {
                  key: "sellableQty",
                  header: "数量 / 版本",
                  className: "text-right",
                  cell: (r) => (
                    <span className="font-mono text-xs">
                      {r.sellableQty} (v{r.reportVersion}
                      {r.forceReport ? " · 强制" : ""})
                    </span>
                  ),
                },
                {
                  key: "status",
                  header: "状态",
                  cell: (r) => <B2Badge status={r.status} labels={InventoryReportStatusLabels} />,
                },
                {
                  key: "adapterName",
                  header: "适配器",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">{r.adapterName}</span>
                  ),
                },
                {
                  key: "responseMessage",
                  header: "回执 / 原因",
                  cell: (r) => (
                    <span className="text-xs text-muted-foreground">
                      {r.responseMessage ?? r.externalRequestId ?? "—"}
                    </span>
                  ),
                },
              ]}
              data={reportRecordsQuery.content ?? []}
              loading={reportRecordsQuery.isLoading}
              error={reportRecordsQuery.error as Error | null}
              pagination={reportRecordsQuery.pagination}
              rowKey={(r) => r.reportRequestId || String(r.id ?? "")}
              emptyText="暂无可售库存上报回执流水"
            />
          </div>
        </div>
      )}
    </div>
  )
}

function PlatformSyncCard({
  platform,
  snapshot,
  busy,
  triggering,
  onTrigger,
}: {
  platform: SalesPlatform
  snapshot?: SyncSnapshot
  busy: boolean
  triggering: boolean
  onTrigger: () => void
}) {
  const badgeStatus = !snapshot ? "PENDING" : snapshot.failed > 0 ? "EXCEPTION" : "ACTIVE"
  const platformLabel = SalesPlatformLabels[platform] ?? platform

  return (
    <div className="rounded-xl border bg-card p-5 flex flex-col gap-4">
      <div className="flex items-start justify-between gap-2">
        <div>
          <div className="text-base font-semibold">{platformLabel}</div>
          <div className="text-muted-foreground font-mono text-xs">{platform}</div>
        </div>
        <B2Badge status={badgeStatus} labels={SYNC_CARD_BADGE_LABELS} />
      </div>

      <div className="grid grid-cols-3 gap-2 rounded-lg bg-muted/40 px-3 py-2.5">
        <div>
          <div className="text-muted-foreground text-[11px]">本轮拉取</div>
          <div className="font-mono text-base font-semibold">
            {snapshot ? snapshot.pulled : "—"}
          </div>
        </div>
        <div>
          <div className="text-muted-foreground text-[11px]">成功投递</div>
          <div
            className={cn(
              "font-mono text-base font-semibold",
              snapshot && snapshot.published > 0 && "text-emerald-600",
            )}
          >
            {snapshot ? snapshot.published : "—"}
          </div>
        </div>
        <div>
          <div className="text-muted-foreground text-[11px]">投递失败</div>
          <div
            className={cn(
              "font-mono text-base font-semibold",
              snapshot && snapshot.failed > 0 && "text-red-600",
            )}
          >
            {snapshot ? snapshot.failed : "—"}
          </div>
        </div>
      </div>

      <div className="space-y-1 text-xs">
        <div className="flex items-center justify-between gap-2">
          <span className="text-muted-foreground">最近轮次</span>
          <span className="font-mono">
            {snapshot ? formatDateTimeWithSeconds(snapshot.lastTickAt) : "尚无拉单记录"}
          </span>
        </div>
        <div className="flex items-center justify-between gap-2">
          <span className="text-muted-foreground">本轮耗时</span>
          <span className="font-mono">{snapshot ? `${snapshot.elapsedMs} ms` : "—"}</span>
        </div>
      </div>

      <PermissionGate permission="order:sync:trigger">
        <Button
          size="sm"
          variant={snapshot ? "default" : "outline"}
          className="mt-auto w-full rounded-lg"
          disabled={busy}
          onClick={onTrigger}
        >
          {triggering ? (
            <>
              <Loader2Icon className="mr-1.5 size-3.5 animate-spin" />
              拉单中…
            </>
          ) : (
            <>
              <PlayIcon className="mr-1.5 size-3.5" />
              触发一轮拉单
            </>
          )}
        </Button>
      </PermissionGate>
    </div>
  )
}
