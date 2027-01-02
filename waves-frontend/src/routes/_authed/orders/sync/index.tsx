import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import {
  B2Badge,
  B2ErrorCard,
  B2PageHeader,
  B2Table,
  SectionTitle,
  auditTimeColumn,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { type RawPayloadDocumentView, RawPayloadSheet } from "@/features/sync/raw-payload-sheet"
import {
  useExternalOrders,
  useExternalProducts,
  useFulfillmentWritebacks,
  useInventoryReportRecords,
  useInventoryReportStates,
  useMockPlatformStocks,
  useOrderCancels,
  useReplayExternalOrder,
  useReplayExternalOrdersBatch,
  useReplayExternalProduct,
  useReplayExternalProductsBatch,
  useRetryFulfillmentWriteback,
  useRetryOrderCancel,
  useSyncCapabilities,
  useSyncStatus,
  useTriggerPlatformSync,
  useTriggerProductSync,
} from "@/lib/queries/use-sync"
import { SalesPlatformLabels } from "@/lib/schemas/common"
import {
  type AdapterCapabilityResponse,
  type DocumentProjectionStatus,
  DocumentProjectionStatusLabels,
  type ExternalOrderDocumentResponse,
  type ExternalProductDocumentResponse,
  type FulfillmentWritebackResponse,
  type InventoryReportRecordResponse,
  type InventoryReportStateResponse,
  type InventoryReportStatus,
  InventoryReportStatusLabels,
  type MockPlatformStockResponse,
  type OrderCancelWritebackResponse,
  PlatformCapabilityLabels,
  SYNC_PLATFORMS,
  type SalesPlatform,
  type SyncSnapshot,
  type WritebackStatus,
  WritebackStatusLabels,
} from "@/lib/schemas/sync"
import { paginationSearchSchema } from "@/lib/search"
import { cn, formatDateTime } from "@/lib/utils"
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router"
import {
  Code2Icon,
  Loader2Icon,
  PlayIcon,
  RefreshCwIcon,
  RotateCcwIcon,
  SearchIcon,
} from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const orderSyncSearchSchema = paginationSearchSchema.extend({
  tab: z
    .enum(["orders", "products", "inventory-reports", "fulfillment-writebacks", "order-cancels"])
    .optional(),
  shopCode: z.string().optional(),
  platformSku: z.string().optional(),
  status: z.string().optional(),
  externalId: z.string().optional(),
  packageCode: z.string().optional(),
  salesOrderCode: z.string().optional(),
})

export const Route = createFileRoute("/_authed/orders/sync/")({
  validateSearch: orderSyncSearchSchema,
  component: OrderSyncPage,
})

type SyncTab = NonNullable<z.infer<typeof orderSyncSearchSchema>["tab"]>

const TABS: { key: SyncTab; label: string }[] = [
  { key: "orders", label: "订单同步与原始文档" },
  { key: "products", label: "商品同步与原始文档" },
  { key: "inventory-reports", label: "可售库存上报台账" },
  { key: "fulfillment-writebacks", label: "物流跟踪号回写" },
  { key: "order-cancels", label: "取消订单回写" },
]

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

function parseDocStatus(raw?: string): DocumentProjectionStatus | undefined {
  if (raw === "RAW_SAVED" || raw === "PUBLISHED" || raw === "SKIPPED" || raw === "FAILED") {
    return raw
  }
  return undefined
}

function parseWritebackStatus(raw?: string): WritebackStatus | undefined {
  if (
    raw === "FULFILLMENT_CREATED" ||
    raw === "SUCCESS" ||
    raw === "FAILED" ||
    raw === "SKIPPED_UNSUPPORTED"
  ) {
    return raw
  }
  return undefined
}

function OrderSyncPage() {
  const search = Route.useSearch()
  const navigate = useNavigate()
  const activeTab: SyncTab = search.tab ?? "orders"

  const [autoRefresh, setAutoRefresh] = useState(true)
  const [triggerLogs, setTriggerLogs] = useState<TriggerLogEntry[]>([])
  const [shopInput, setShopInput] = useState(search.shopCode ?? "")
  const [platformSkuInput, setPlatformSkuInput] = useState(search.platformSku ?? "")
  const [statusInput, setStatusInput] = useState(search.status ?? "")
  const [externalIdInput, setExternalIdInput] = useState(search.externalId ?? "")
  const [packageCodeInput, setPackageCodeInput] = useState(search.packageCode ?? "")
  const [salesOrderCodeInput, setSalesOrderCodeInput] = useState(search.salesOrderCode ?? "")

  const [listPage, setListPage] = useState(0)
  const [listSize, setListSize] = useState(10)
  const [statePage, setStatePage] = useState(0)
  const [stateSize, setStateSize] = useState(10)
  const [previewDoc, setPreviewDoc] = useState<{
    kind: "order" | "product"
    view: RawPayloadDocumentView
  } | null>(null)

  const capabilitiesQuery = useSyncCapabilities()
  const statusQuery = useSyncStatus(autoRefresh && activeTab === "orders")
  const triggerMutation = useTriggerPlatformSync()
  const triggerProductsMutation = useTriggerProductSync()
  const triggeringPlatform = triggerMutation.isPending ? triggerMutation.variables : undefined

  const docStatus = parseDocStatus(search.status)
  const wbStatus = parseWritebackStatus(search.status)

  const externalOrdersQuery = useExternalOrders(
    listPage,
    listSize,
    { shopCode: search.shopCode, status: docStatus, externalId: search.externalId },
    activeTab === "orders",
  )
  const replayOrderMutation = useReplayExternalOrder()
  const replayOrdersBatchMutation = useReplayExternalOrdersBatch()

  const externalProductsQuery = useExternalProducts(
    listPage,
    listSize,
    { shopCode: search.shopCode, status: docStatus, externalId: search.externalId },
    activeTab === "products",
  )
  const replayProductMutation = useReplayExternalProduct()
  const replayProductsBatchMutation = useReplayExternalProductsBatch()

  const reportStatesQuery = useInventoryReportStates(
    statePage,
    stateSize,
    { shopCode: search.shopCode, platformSku: search.platformSku },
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
    { shopCode: search.shopCode, platformSku: search.platformSku, status: parsedRecordStatus },
    activeTab === "inventory-reports",
  )
  const mockStockQuery = useMockPlatformStocks(
    { shopCode: search.shopCode, platformSku: search.platformSku },
    activeTab === "inventory-reports",
  )

  const fulfillmentWbQuery = useFulfillmentWritebacks(
    listPage,
    listSize,
    {
      shopCode: search.shopCode,
      status: wbStatus,
      packageCode: search.packageCode,
      salesOrderCode: search.salesOrderCode,
    },
    activeTab === "fulfillment-writebacks",
  )
  const retryFulfillmentMutation = useRetryFulfillmentWriteback()

  const orderCancelsQuery = useOrderCancels(
    listPage,
    listSize,
    {
      shopCode: search.shopCode,
      status: wbStatus,
      salesOrderCode: search.salesOrderCode,
    },
    activeTab === "order-cancels",
  )
  const retryCancelMutation = useRetryOrderCancel()

  const statusMap = statusQuery.data ?? {}
  const orderedPlatforms = [...SYNC_PLATFORMS].sort((a, b) => {
    const hasA = Boolean(statusMap[a])
    const hasB = Boolean(statusMap[b])
    if (hasA === hasB) return 0
    return hasA ? -1 : 1
  })

  function updateSearch(patch: Partial<z.infer<typeof orderSyncSearchSchema>>) {
    setListPage(0)
    setStatePage(0)
    void navigate({
      to: ".",
      search: (prev) => ({ ...prev, ...patch, page: undefined }),
    })
  }

  function refreshCurrentTab() {
    void capabilitiesQuery.refetch()
    if (activeTab === "orders") {
      void Promise.all([statusQuery.refetch(), externalOrdersQuery.refetch()])
    } else if (activeTab === "products") {
      void externalProductsQuery.refetch()
    } else if (activeTab === "inventory-reports") {
      void Promise.all([reportStatesQuery.refetch(), mockStockQuery.refetch()])
    } else if (activeTab === "fulfillment-writebacks") {
      void fulfillmentWbQuery.refetch()
    } else {
      void orderCancelsQuery.refetch()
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

  async function handleTriggerProducts() {
    try {
      const count = await triggerProductsMutation.mutateAsync()
      toast.success(`已触发外部商品拉取，本轮投影发布 ${count} 条 SKU`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "触发商品拉取失败")
    }
  }

  async function handleReplayOrder(id: number) {
    try {
      const res = await replayOrderMutation.mutateAsync({ id, forceReplay: true })
      toast.success(`已重放订单 ${res.externalOrderId}（状态：${res.projectionStatus}）`)
      if (previewDoc?.kind === "order" && previewDoc.view.id === id) {
        setPreviewDoc({ kind: "order", view: orderDocToView(res) })
      }
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "订单重放失败")
    }
  }

  async function handleReplayOrdersBatch() {
    try {
      const res = await replayOrdersBatchMutation.mutateAsync({
        shopCode: search.shopCode,
        status: docStatus,
        externalId: search.externalId,
        forceReplay: true,
        limit: 200,
      })
      toast.success(
        `批量重放完成：命中 ${res.matched}，成功 ${res.published}，跳过 ${res.skipped}，失败 ${res.failed}`,
      )
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "批量重放失败")
    }
  }

  async function handleReplayProduct(id: number) {
    try {
      const res = await replayProductMutation.mutateAsync({ id, forceReplay: true })
      toast.success(`已重放商品 ${res.externalProductId}（SKU 数：${res.mappedSkuCount}）`)
      if (previewDoc?.kind === "product" && previewDoc.view.id === id) {
        setPreviewDoc({ kind: "product", view: productDocToView(res) })
      }
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "商品重放失败")
    }
  }

  async function handleReplayProductsBatch() {
    try {
      const res = await replayProductsBatchMutation.mutateAsync({
        shopCode: search.shopCode,
        status: docStatus,
        externalId: search.externalId,
        forceReplay: true,
        limit: 200,
      })
      toast.success(
        `批量重放完成：命中 ${res.matched}，成功 ${res.published}，跳过 ${res.skipped}，失败 ${res.failed}`,
      )
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "批量重放失败")
    }
  }

  async function handleRetryFulfillment(packageCode: string) {
    try {
      const res = await retryFulfillmentMutation.mutateAsync(packageCode)
      toast.success(`已重试物流回写 ${packageCode}：${WritebackStatusLabels[res.status]}`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "物流回写重试失败")
    }
  }

  async function handleRetryCancel(salesOrderCode: string) {
    try {
      const res = await retryCancelMutation.mutateAsync(salesOrderCode)
      toast.success(`已重试取消回写 ${salesOrderCode}：${WritebackStatusLabels[res.status]}`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "取消回写重试失败")
    }
  }

  const isFetchingAny =
    statusQuery.isFetching ||
    reportStatesQuery.isFetching ||
    externalOrdersQuery.isFetching ||
    externalProductsQuery.isFetching ||
    fulfillmentWbQuery.isFetching ||
    orderCancelsQuery.isFetching

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="渠道集成中枢控制台"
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
              disabled={isFetchingAny}
              onClick={refreshCurrentTab}
            >
              <RefreshCwIcon className={cn("mr-1.5 size-3.5", isFetchingAny && "animate-spin")} />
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

      {/* 适配器 5 能力状态条 */}
      {capabilitiesQuery.data && capabilitiesQuery.data.length > 0 && (
        <CapabilitiesStrip capabilities={capabilitiesQuery.data} />
      )}

      {/* 5 Tab 切换 */}
      <div className="border-b2-line flex flex-wrap items-center gap-2 border-b pb-3">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => updateSearch({ tab: t.key, status: undefined })}
            className={cn(
              "rounded-lg px-3 py-1.5 text-sm font-medium transition-colors",
              activeTab === t.key
                ? "bg-primary text-primary-foreground shadow-xs"
                : "text-muted-foreground hover:bg-muted hover:text-foreground",
            )}
          >
            {t.label}
          </button>
        ))}
      </div>

      {/* Tab 1 · 订单同步与原始文档 */}
      {activeTab === "orders" && (
        <div className="space-y-5">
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
            <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
              <SectionTitle note="外部拉取的原始 JSONB 报文全量留存，支持预览与单条/批量离线重放至 ERP">
                外部原始订单文档
              </SectionTitle>
              <PermissionGate permission="order:sync:replay">
                <Button
                  size="sm"
                  variant="outline"
                  disabled={replayOrdersBatchMutation.isPending}
                  onClick={handleReplayOrdersBatch}
                >
                  <RotateCcwIcon className="mr-1.5 size-3.5" />
                  批量重放当前筛选
                </Button>
              </PermissionGate>
            </div>
            <DocumentFilterForm
              shopInput={shopInput}
              externalIdInput={externalIdInput}
              statusInput={statusInput}
              externalPlaceholder="外部订单 ID"
              onShopChange={setShopInput}
              onExternalIdChange={setExternalIdInput}
              onStatusChange={setStatusInput}
              onSubmit={() =>
                updateSearch({
                  shopCode: shopInput.trim().toUpperCase() || undefined,
                  externalId: externalIdInput.trim() || undefined,
                  status: statusInput || undefined,
                })
              }
            />
            <B2Table<ExternalOrderDocumentResponse>
              columns={[
                {
                  key: "externalOrderId",
                  header: "外部订单 ID",
                  cell: (r) => <span className="font-mono text-xs">{r.externalOrderId}</span>,
                },
                {
                  key: "shopCode",
                  header: "店铺 / 平台",
                  cell: (r) => (
                    <span className="font-mono text-xs">
                      {r.shopCode} / {SalesPlatformLabels[r.salesPlatform]}
                    </span>
                  ),
                },
                {
                  key: "mappedOrderCode",
                  header: "ERP 订单",
                  cell: (r) =>
                    r.mappedOrderCode ? (
                      <DocRef type="sales-order" code={r.mappedOrderCode} />
                    ) : (
                      <span className="text-muted-foreground text-xs">—</span>
                    ),
                },
                {
                  key: "projectionStatus",
                  header: "投影状态",
                  cell: (r) => (
                    <B2Badge status={r.projectionStatus} labels={DocumentProjectionStatusLabels} />
                  ),
                },
                {
                  key: "replayCount",
                  header: "重放",
                  className: "text-right",
                  cell: (r) => <span className="font-mono text-xs">{r.replayCount}</span>,
                },
                {
                  key: "lastFetchedAt",
                  header: "最近拉取",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {formatDateTime(r.lastFetchedAt)}
                    </span>
                  ),
                },
                auditTimeColumn<ExternalOrderDocumentResponse>(),
                {
                  key: "actions",
                  header: "操作",
                  cell: (r) => (
                    <div className="flex items-center gap-1">
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => setPreviewDoc({ kind: "order", view: orderDocToView(r) })}
                      >
                        <Code2Icon className="mr-1 size-3.5" />
                        JSON
                      </Button>
                      <PermissionGate permission="order:sync:replay">
                        <Button
                          size="sm"
                          variant="outline"
                          disabled={r.id === null || replayOrderMutation.isPending}
                          onClick={() => r.id !== null && void handleReplayOrder(r.id)}
                        >
                          重放
                        </Button>
                      </PermissionGate>
                    </div>
                  ),
                },
              ]}
              data={externalOrdersQuery.data?.content ?? []}
              loading={externalOrdersQuery.isLoading}
              error={externalOrdersQuery.error as Error | null}
              pagination={
                externalOrdersQuery.data
                  ? {
                      page: listPage,
                      size: listSize,
                      total: externalOrdersQuery.data.total,
                      onPageChange: setListPage,
                      onSizeChange: (nextSize) => {
                        setListPage(0)
                        setListSize(nextSize)
                      },
                    }
                  : undefined
              }
              rowKey={(r) => `${r.shopCode}:${r.externalOrderId}`}
              emptyText="暂无外部原始订单文档（启用真实平台拉单后在此留存）"
            />
          </div>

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
        </div>
      )}

      {/* Tab 2 · 商品同步与原始文档 */}
      {activeTab === "products" && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <SectionTitle note="同步商品原始报文同时提取 inventory_sync_meta JSONB，供库存上报热路径零 GET 直推">
              外部原始商品文档
            </SectionTitle>
            <div className="flex items-center gap-2">
              <PermissionGate permission="order:sync:trigger">
                <Button
                  size="sm"
                  disabled={triggerProductsMutation.isPending}
                  onClick={handleTriggerProducts}
                >
                  {triggerProductsMutation.isPending ? (
                    <Loader2Icon className="mr-1.5 size-3.5 animate-spin" />
                  ) : (
                    <PlayIcon className="mr-1.5 size-3.5" />
                  )}
                  手动拉取商品
                </Button>
              </PermissionGate>
              <PermissionGate permission="order:sync:replay">
                <Button
                  size="sm"
                  variant="outline"
                  disabled={replayProductsBatchMutation.isPending}
                  onClick={handleReplayProductsBatch}
                >
                  <RotateCcwIcon className="mr-1.5 size-3.5" />
                  批量重放当前筛选
                </Button>
              </PermissionGate>
            </div>
          </div>

          <DocumentFilterForm
            shopInput={shopInput}
            externalIdInput={externalIdInput}
            statusInput={statusInput}
            externalPlaceholder="外部商品 ID"
            onShopChange={setShopInput}
            onExternalIdChange={setExternalIdInput}
            onStatusChange={setStatusInput}
            onSubmit={() =>
              updateSearch({
                shopCode: shopInput.trim().toUpperCase() || undefined,
                externalId: externalIdInput.trim() || undefined,
                status: statusInput || undefined,
              })
            }
          />

          <B2Table<ExternalProductDocumentResponse>
            columns={[
              {
                key: "externalProductId",
                header: "外部商品 ID",
                cell: (r) => <span className="font-mono text-xs">{r.externalProductId}</span>,
              },
              {
                key: "shopCode",
                header: "店铺 / 平台",
                cell: (r) => (
                  <span className="font-mono text-xs">
                    {r.shopCode} / {SalesPlatformLabels[r.salesPlatform]}
                  </span>
                ),
              },
              {
                key: "mappedSkuCount",
                header: "变体 SKU 数",
                className: "text-right",
                cell: (r) => <span className="font-mono text-xs">{r.mappedSkuCount}</span>,
              },
              {
                key: "projectionStatus",
                header: "投影状态",
                cell: (r) => (
                  <B2Badge status={r.projectionStatus} labels={DocumentProjectionStatusLabels} />
                ),
              },
              {
                key: "replayCount",
                header: "重放",
                className: "text-right",
                cell: (r) => <span className="font-mono text-xs">{r.replayCount}</span>,
              },
              {
                key: "lastFetchedAt",
                header: "最近拉取",
                cell: (r) => (
                  <span className="font-mono text-xs text-muted-foreground">
                    {formatDateTime(r.lastFetchedAt)}
                  </span>
                ),
              },
              auditTimeColumn<ExternalProductDocumentResponse>(),
              {
                key: "actions",
                header: "操作",
                cell: (r) => (
                  <div className="flex items-center gap-1">
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => setPreviewDoc({ kind: "product", view: productDocToView(r) })}
                    >
                      <Code2Icon className="mr-1 size-3.5" />
                      JSON
                    </Button>
                    <PermissionGate permission="order:sync:replay">
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={r.id === null || replayProductMutation.isPending}
                        onClick={() => r.id !== null && void handleReplayProduct(r.id)}
                      >
                        重放
                      </Button>
                    </PermissionGate>
                  </div>
                ),
              },
            ]}
            data={externalProductsQuery.data?.content ?? []}
            loading={externalProductsQuery.isLoading}
            error={externalProductsQuery.error as Error | null}
            pagination={
              externalProductsQuery.data
                ? {
                    page: listPage,
                    size: listSize,
                    total: externalProductsQuery.data.total,
                    onPageChange: setListPage,
                    onSizeChange: (nextSize) => {
                      setListPage(0)
                      setListSize(nextSize)
                    },
                  }
                : undefined
            }
            rowKey={(r) => `${r.shopCode}:${r.externalProductId}`}
            emptyText="暂无外部原始商品文档"
          />
        </div>
      )}

      {/* Tab 3 · 可售库存上报 */}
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
                auditTimeColumn<InventoryReportStateResponse>(),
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

      {/* Tab 4 · 物流跟踪号回写 */}
      {activeTab === "fulfillment-writebacks" && (
        <div className="space-y-4">
          <SectionTitle note="包裹交接后经 Kafka 异步回写外部平台（两步协议 + 双重幂等断点续传）">
            物流跟踪号回写台账
          </SectionTitle>
          <form
            className="flex flex-wrap items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({
                shopCode: shopInput.trim().toUpperCase() || undefined,
                packageCode: packageCodeInput.trim() || undefined,
                salesOrderCode: salesOrderCodeInput.trim() || undefined,
                status: statusInput || undefined,
              })
            }}
          >
            <Input
              className="w-36"
              value={shopInput}
              onChange={(e) => setShopInput(e.target.value)}
              placeholder="店铺编码"
            />
            <Input
              className="w-44"
              value={salesOrderCodeInput}
              onChange={(e) => setSalesOrderCodeInput(e.target.value)}
              placeholder="Waves 销售订单号"
            />
            <Input
              className="w-40"
              value={packageCodeInput}
              onChange={(e) => setPackageCodeInput(e.target.value)}
              placeholder="包裹编码"
            />
            <select
              className="h-9 rounded-md border bg-background px-3 text-sm"
              value={statusInput}
              onChange={(e) => setStatusInput(e.target.value)}
            >
              <option value="">全部状态</option>
              <option value="SUCCESS">回写成功</option>
              <option value="FULFILLMENT_CREATED">待回写运单</option>
              <option value="FAILED">回写失败</option>
              <option value="SKIPPED_UNSUPPORTED">未启用适配器</option>
            </select>
            <Button type="submit" size="sm" variant="outline">
              <SearchIcon className="mr-1.5 size-3.5" />
              筛选
            </Button>
          </form>

          <B2Table<FulfillmentWritebackResponse>
            columns={[
              {
                key: "salesOrderCode",
                header: "Waves 订单号",
                cell: (r) => <DocRef type="sales-order" code={r.salesOrderCode} />,
              },
              {
                key: "platformOrderNo",
                header: "平台单号 / 店铺",
                cell: (r) => (
                  <span className="font-mono text-xs">
                    {r.platformOrderNo} ({r.shopCode})
                  </span>
                ),
              },
              {
                key: "packageCode",
                header: "包裹 / 运单号",
                cell: (r) => (
                  <div className="font-mono text-xs">
                    <div>{r.packageCode}</div>
                    <div className="text-muted-foreground">{r.trackingNo}</div>
                  </div>
                ),
              },
              {
                key: "externalFulfillmentId",
                header: "外部 Fulfillment ID",
                cell: (r) => (
                  <span className="font-mono text-xs text-muted-foreground">
                    {r.externalFulfillmentId ?? "—"}
                  </span>
                ),
              },
              {
                key: "status",
                header: "状态",
                cell: (r) => <B2Badge status={r.status} labels={WritebackStatusLabels} />,
              },
              {
                key: "lastError",
                header: "重试 / 错误说明",
                cell: (r) => (
                  <div
                    className="max-w-xs truncate text-xs text-muted-foreground"
                    title={r.lastError ?? ""}
                  >
                    {r.retryCount > 0 ? `[${r.retryCount}] ` : ""}
                    {r.lastError ?? "—"}
                  </div>
                ),
              },
              auditTimeColumn<FulfillmentWritebackResponse>(),
              {
                key: "actions",
                header: "操作",
                cell: (r) =>
                  r.status !== "SUCCESS" ? (
                    <PermissionGate permission="order:sync:writeback:write">
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={retryFulfillmentMutation.isPending}
                        onClick={() => void handleRetryFulfillment(r.packageCode)}
                      >
                        重试
                      </Button>
                    </PermissionGate>
                  ) : (
                    <span className="text-muted-foreground text-xs">—</span>
                  ),
              },
            ]}
            data={fulfillmentWbQuery.data?.content ?? []}
            loading={fulfillmentWbQuery.isLoading}
            error={fulfillmentWbQuery.error as Error | null}
            pagination={
              fulfillmentWbQuery.data
                ? {
                    page: listPage,
                    size: listSize,
                    total: fulfillmentWbQuery.data.total,
                    onPageChange: setListPage,
                    onSizeChange: (nextSize) => {
                      setListPage(0)
                      setListSize(nextSize)
                    },
                  }
                : undefined
            }
            rowKey={(r) => r.packageCode}
            emptyText="暂无物流跟踪号回写记录"
          />
        </div>
      )}

      {/* Tab 5 · 取消订单回写 */}
      {activeTab === "order-cancels" && (
        <div className="space-y-4">
          <SectionTitle note="Waves 取消未发货销售订单后经 Kafka 异步同步取消外部平台订单">
            取消订单回写台账
          </SectionTitle>
          <form
            className="flex flex-wrap items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({
                shopCode: shopInput.trim().toUpperCase() || undefined,
                salesOrderCode: salesOrderCodeInput.trim() || undefined,
                status: statusInput || undefined,
              })
            }}
          >
            <Input
              className="w-36"
              value={shopInput}
              onChange={(e) => setShopInput(e.target.value)}
              placeholder="店铺编码"
            />
            <Input
              className="w-44"
              value={salesOrderCodeInput}
              onChange={(e) => setSalesOrderCodeInput(e.target.value)}
              placeholder="Waves 销售订单号"
            />
            <select
              className="h-9 rounded-md border bg-background px-3 text-sm"
              value={statusInput}
              onChange={(e) => setStatusInput(e.target.value)}
            >
              <option value="">全部状态</option>
              <option value="SUCCESS">回写成功</option>
              <option value="FAILED">回写失败</option>
              <option value="SKIPPED_UNSUPPORTED">未启用适配器</option>
            </select>
            <Button type="submit" size="sm" variant="outline">
              <SearchIcon className="mr-1.5 size-3.5" />
              筛选
            </Button>
          </form>

          <B2Table<OrderCancelWritebackResponse>
            columns={[
              {
                key: "salesOrderCode",
                header: "Waves 订单号",
                cell: (r) => <DocRef type="sales-order" code={r.salesOrderCode} />,
              },
              {
                key: "platformOrderNo",
                header: "平台单号 / 店铺",
                cell: (r) => (
                  <span className="font-mono text-xs">
                    {r.platformOrderNo} ({r.shopCode})
                  </span>
                ),
              },
              {
                key: "reason",
                header: "取消原因",
                cell: (r) => (
                  <span className="text-xs text-muted-foreground">{r.reason ?? "—"}</span>
                ),
              },
              {
                key: "status",
                header: "状态",
                cell: (r) => <B2Badge status={r.status} labels={WritebackStatusLabels} />,
              },
              {
                key: "lastError",
                header: "重试 / 错误说明",
                cell: (r) => (
                  <div
                    className="max-w-xs truncate text-xs text-muted-foreground"
                    title={r.lastError ?? ""}
                  >
                    {r.retryCount > 0 ? `[${r.retryCount}] ` : ""}
                    {r.lastError ?? "—"}
                  </div>
                ),
              },
              auditTimeColumn<OrderCancelWritebackResponse>(),
              {
                key: "actions",
                header: "操作",
                cell: (r) =>
                  r.status !== "SUCCESS" ? (
                    <PermissionGate permission="order:sync:writeback:write">
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={retryCancelMutation.isPending}
                        onClick={() => void handleRetryCancel(r.salesOrderCode)}
                      >
                        重试
                      </Button>
                    </PermissionGate>
                  ) : (
                    <span className="text-muted-foreground text-xs">—</span>
                  ),
              },
            ]}
            data={orderCancelsQuery.data?.content ?? []}
            loading={orderCancelsQuery.isLoading}
            error={orderCancelsQuery.error as Error | null}
            pagination={
              orderCancelsQuery.data
                ? {
                    page: listPage,
                    size: listSize,
                    total: orderCancelsQuery.data.total,
                    onPageChange: setListPage,
                    onSizeChange: (nextSize) => {
                      setListPage(0)
                      setListSize(nextSize)
                    },
                  }
                : undefined
            }
            rowKey={(r) => r.salesOrderCode}
            emptyText="暂无取消订单回写记录"
          />
        </div>
      )}

      <RawPayloadSheet
        doc={previewDoc?.view ?? null}
        open={previewDoc !== null}
        onOpenChange={(open) => {
          if (!open) setPreviewDoc(null)
        }}
        replaying={replayOrderMutation.isPending || replayProductMutation.isPending}
        onReplay={(doc) => {
          if (doc.id === null) return
          if (previewDoc?.kind === "order") {
            void handleReplayOrder(doc.id)
          } else {
            void handleReplayProduct(doc.id)
          }
        }}
      />
    </div>
  )
}

function orderDocToView(doc: ExternalOrderDocumentResponse): RawPayloadDocumentView {
  return {
    id: doc.id,
    title: "外部订单原始报文",
    externalId: doc.externalOrderId,
    shopCode: doc.shopCode,
    salesPlatform: doc.salesPlatform,
    adapterName: doc.adapterName,
    projectionStatus: doc.projectionStatus,
    payloadHash: doc.payloadHash,
    mapperVersion: doc.mapperVersion,
    replayCount: doc.replayCount,
    lastReplayedAt: doc.lastReplayedAt,
    lastError: doc.lastError,
    rawPayload: doc.rawPayload,
    firstFetchedAt: doc.firstFetchedAt,
    lastFetchedAt: doc.lastFetchedAt,
  }
}

function productDocToView(doc: ExternalProductDocumentResponse): RawPayloadDocumentView {
  return {
    id: doc.id,
    title: "外部商品原始报文",
    externalId: doc.externalProductId,
    shopCode: doc.shopCode,
    salesPlatform: doc.salesPlatform,
    adapterName: doc.adapterName,
    projectionStatus: doc.projectionStatus,
    payloadHash: doc.payloadHash,
    mapperVersion: doc.mapperVersion,
    replayCount: doc.replayCount,
    lastReplayedAt: doc.lastReplayedAt,
    lastError: doc.lastError,
    rawPayload: doc.rawPayload,
    firstFetchedAt: doc.firstFetchedAt,
    lastFetchedAt: doc.lastFetchedAt,
  }
}

function CapabilitiesStrip({ capabilities }: { capabilities: AdapterCapabilityResponse[] }) {
  return (
    <div className="flex flex-wrap items-center gap-2 rounded-xl border bg-muted/20 px-3 py-2.5">
      <span className="text-muted-foreground mr-1 text-xs font-medium">适配器能力：</span>
      {capabilities.map((cap) => (
        <span
          key={`${cap.adapterName}:${cap.capability}`}
          className={cn(
            "inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs",
            cap.enabled
              ? "border-emerald-200 bg-emerald-50 text-emerald-700"
              : "border-border bg-background text-muted-foreground",
          )}
        >
          <span
            className={cn(
              "size-1.5 rounded-full",
              cap.enabled ? "bg-emerald-500" : "bg-muted-foreground/40",
            )}
          />
          <span>{PlatformCapabilityLabels[cap.capability]}</span>
          <span className="font-mono opacity-80">
            {cap.adapterName}
            {cap.shopCode ? ` (${cap.shopCode})` : ""}
          </span>
        </span>
      ))}
    </div>
  )
}

function DocumentFilterForm({
  shopInput,
  externalIdInput,
  statusInput,
  externalPlaceholder,
  onShopChange,
  onExternalIdChange,
  onStatusChange,
  onSubmit,
}: {
  shopInput: string
  externalIdInput: string
  statusInput: string
  externalPlaceholder: string
  onShopChange: (v: string) => void
  onExternalIdChange: (v: string) => void
  onStatusChange: (v: string) => void
  onSubmit: () => void
}) {
  return (
    <form
      className="mb-3 flex flex-wrap items-center gap-2"
      onSubmit={(e) => {
        e.preventDefault()
        onSubmit()
      }}
    >
      <Input
        className="w-36"
        value={shopInput}
        onChange={(e) => onShopChange(e.target.value)}
        placeholder="店铺编码"
      />
      <Input
        className="w-48"
        value={externalIdInput}
        onChange={(e) => onExternalIdChange(e.target.value)}
        placeholder={externalPlaceholder}
      />
      <select
        className="h-9 rounded-md border bg-background px-3 text-sm"
        value={statusInput}
        onChange={(e) => onStatusChange(e.target.value)}
      >
        <option value="">全部投影状态</option>
        <option value="PUBLISHED">已投影发布</option>
        <option value="RAW_SAVED">仅留存</option>
        <option value="SKIPPED">已跳过</option>
        <option value="FAILED">映射失败</option>
      </select>
      <Button type="submit" size="sm" variant="outline">
        <SearchIcon className="mr-1.5 size-3.5" />
        筛选
      </Button>
    </form>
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
