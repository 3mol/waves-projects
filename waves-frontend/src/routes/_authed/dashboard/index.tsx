import { PermissionGate } from "@/components/auth/permission-gate"
import { Input } from "@/components/ui/input"
import { B2PageHeader, B2Table, ConfirmActionButton, SectionTitle } from "@/features/common/b2"
import { StatsBarBreakdown } from "@/features/stats/stats-bar-breakdown"
import { StatsKpiCard } from "@/features/stats/stats-kpi-card"
import { StatsTrendChart } from "@/features/stats/stats-trend-chart"
import { ApiError } from "@/lib/api/client"
import {
  useStatsFulfillment,
  useStatsInventoryValuation,
  useStatsOverview,
  useStatsShops,
  useStatsTopSkus,
  useStatsTrends,
  useTriggerStatsRebuild,
} from "@/lib/queries/use-stats"
import { SalesPlatformLabels, SalesPlatformSchema } from "@/lib/schemas/common"
import {
  type StatsInventoryValuationItem,
  StatsRangeLabels,
  type StatsRangePreset,
  StatsRangePresetSchema,
  type StatsSkuDimension,
  StatsSkuDimensionSchema,
  type StatsSkuSort,
  StatsSkuSortSchema,
  type StatsTopSkuItem,
  computeDeltaPercent,
  fillMissingTrendDates,
  formatPercent,
  resolveStatsDateRange,
} from "@/lib/schemas/stats"
import { cn, formatDateTime, formatMoney } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const DashboardSearchSchema = z.object({
  range: StatsRangePresetSchema.optional().catch(undefined),
  platform: SalesPlatformSchema.optional().catch(undefined),
  tab: z.enum(["overview", "detail"]).optional().catch(undefined),
  dimension: StatsSkuDimensionSchema.optional().catch(undefined),
  sort: StatsSkuSortSchema.optional().catch(undefined),
})

export const Route = createFileRoute("/_authed/dashboard/")({
  validateSearch: DashboardSearchSchema,
  component: DashboardPage,
})

const RANGE_OPTIONS: StatsRangePreset[] = ["7d", "30d", "90d"]
const PLATFORM_OPTIONS = SalesPlatformSchema.options
const VIEW_TABS: Array<{ key: "overview" | "detail"; label: string }> = [
  { key: "overview", label: "经营总览" },
  { key: "detail", label: "SKU 与履约" },
]

function SegmentedControl<T extends string>({
  options,
  value,
  onChange,
}: {
  options: Array<{ value: T; label: string }>
  value: T
  onChange: (value: T) => void
}) {
  return (
    <div className="border-b2-line bg-b2-paper inline-flex items-center rounded-lg border p-0.5">
      {options.map((opt) => {
        const active = opt.value === value
        return (
          <button
            key={opt.value}
            type="button"
            onClick={() => onChange(opt.value)}
            className={cn(
              "rounded-md px-2.5 py-1 text-xs transition-all",
              active
                ? "bg-card text-b2-accent font-semibold shadow-xs"
                : "text-b2-muted hover:text-b2-ink font-medium",
            )}
          >
            {opt.label}
          </button>
        )
      })}
    </div>
  )
}

function DashboardPage() {
  const search = Route.useSearch()
  const navigate = useNavigate({ from: Route.fullPath })

  const range: StatsRangePreset = search.range ?? "7d"
  const platform = search.platform
  const tab = search.tab ?? "overview"
  const dimension: StatsSkuDimension = search.dimension ?? "PLATFORM_SKU"
  const sort: StatsSkuSort = search.sort ?? "revenue"

  const [warehouseInput, setWarehouseInput] = useState("")
  const [invPage, setInvPage] = useState(0)
  const [invSize, setInvSize] = useState(10)

  const { from, to } = useMemo(() => resolveStatsDateRange(range), [range])

  const overviewQuery = useStatsOverview(from, to)
  const trendsQuery = useStatsTrends(from, to)
  const shopsQuery = useStatsShops(from, to, platform)
  const topSkusQuery = useStatsTopSkus({ from, to, dimension, sort, limit: 20 }, tab === "detail")
  const inventoryQuery = useStatsInventoryValuation({
    warehouseCode: warehouseInput.trim() || undefined,
    page: tab === "detail" ? invPage : 0,
    size: tab === "detail" ? invSize : 10,
  })
  const fulfillmentQuery = useStatsFulfillment(from, to, tab === "detail")
  const rebuildMutation = useTriggerStatsRebuild()

  const ov = overviewQuery.data
  const filledPoints = useMemo(
    () => fillMissingTrendDates(from, to, trendsQuery.data?.points ?? []),
    [from, to, trendsQuery.data?.points],
  )

  const shopBreakdownItems = useMemo(
    () =>
      (shopsQuery.data?.shops ?? []).slice(0, 6).map((s) => ({
        key: `${s.salesPlatform}:${s.shopCode}`,
        label: s.shopCode,
        sublabel: SalesPlatformLabels[s.salesPlatform] ?? s.salesPlatform,
        valueText: `¥${formatMoney(s.gmvEstimateBase)}`,
        shareRate: s.shareRate,
      })),
    [shopsQuery.data?.shops],
  )

  const warehouseBreakdownItems = useMemo(
    () =>
      (inventoryQuery.data?.warehouses ?? []).slice(0, 6).map((w) => ({
        key: w.warehouseCode,
        label: w.warehouseCode,
        sublabel: `${w.skuCount} SKU · ${w.onHandQty} 件`,
        valueText: `¥${formatMoney(w.totalCostBase)}`,
        shareRate: w.shareRate,
      })),
    [inventoryQuery.data?.warehouses],
  )

  function updateSearch(patch: Partial<z.infer<typeof DashboardSearchSchema>>) {
    void navigate({
      search: (prev) => ({
        ...prev,
        ...patch,
      }),
    })
  }

  async function handleRebuild() {
    try {
      const res = await rebuildMutation.mutateAsync({})
      toast.success(`重放重建完成：已处理 ${res.replayedFacts} 条事实（${res.durationMs}ms）`)
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <B2PageHeader title="经营看板" />
          <p className="text-b2-muted mt-0.5 font-mono text-xs">
            统计区间：{from} ~ {to} · 币种：本位币 CNY
          </p>
        </div>
        <PermissionGate permission="stats:admin:write">
          <ConfirmActionButton
            label="重放重建统计"
            variant="outline"
            pending={rebuildMutation.isPending}
            confirmTitle="确认重新计算全部统计数据？"
            confirmDescription="将按历史业务记录全量重新汇总经营统计数据，完成后看板数值会自动刷新。"
            confirmLabel="立即重放"
            onConfirm={handleRebuild}
          />
        </PermissionGate>
      </div>

      {/* 顶部筛选栏：独立视图 Tab + 分组筛选轨道 */}
      <div className="border-b2-line flex flex-wrap items-end justify-between gap-4 border-b">
        <div className="-mb-px flex items-center gap-6">
          {VIEW_TABS.map((item) => {
            const active = tab === item.key
            return (
              <button
                key={item.key}
                type="button"
                onClick={() => updateSearch({ tab: item.key })}
                className={cn(
                  "border-b-2 px-0.5 pb-2.5 text-sm transition-colors",
                  active
                    ? "border-b2-accent text-b2-accent font-semibold"
                    : "text-b2-muted hover:text-b2-ink border-transparent font-medium",
                )}
              >
                {item.label}
              </button>
            )
          })}
        </div>
        <div className="flex flex-wrap items-center gap-3 pb-2">
          <div className="flex items-center gap-2">
            <span className="text-b2-muted text-xs font-medium">时间范围</span>
            <SegmentedControl
              options={RANGE_OPTIONS.map((r) => ({ value: r, label: StatsRangeLabels[r] }))}
              value={range}
              onChange={(nextRange) => updateSearch({ range: nextRange })}
            />
          </div>
          <div className="bg-b2-line hidden h-5 w-px sm:block" aria-hidden="true" />
          <div className="flex items-center gap-2">
            <span className="text-b2-muted text-xs font-medium">销售平台</span>
            <SegmentedControl
              options={[
                { value: "ALL", label: "全部" },
                ...PLATFORM_OPTIONS.map((p) => ({
                  value: p,
                  label: SalesPlatformLabels[p] ?? p,
                })),
              ]}
              value={platform ?? "ALL"}
              onChange={(next) =>
                updateSearch({
                  platform:
                    next === "ALL" ? undefined : (next as (typeof PLATFORM_OPTIONS)[number]),
                })
              }
            />
          </div>
        </div>
      </div>

      {tab === "overview" ? (
        <div className="space-y-5">
          {/* 6 张 KPI 核心指标卡片 */}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
            <StatsKpiCard
              label="确认营收 (CNY)"
              value={ov ? `¥${formatMoney(ov.receivableBase)}` : "—"}
              subtitle={ov ? `估算 GMV ¥${formatMoney(ov.gmvEstimateBase)}` : undefined}
              deltaPercent={
                ov ? computeDeltaPercent(ov.receivableBase, ov.previous.receivableBase) : null
              }
              loading={overviewQuery.isLoading}
            />
            <StatsKpiCard
              label="销售成本 (COGS)"
              value={ov ? `¥${formatMoney(ov.cogsBase)}` : "—"}
              subtitle={ov ? `成本调账 ¥${formatMoney(ov.costAdjustBase)}` : undefined}
              deltaPercent={ov ? computeDeltaPercent(ov.cogsBase, ov.previous.cogsBase) : null}
              loading={overviewQuery.isLoading}
            />
            <StatsKpiCard
              label="毛利 (CNY)"
              value={ov ? `¥${formatMoney(ov.grossProfitBase)}` : "—"}
              subtitle={ov ? `毛利率 ${formatPercent(ov.grossMarginRate)}` : undefined}
              deltaPercent={
                ov ? computeDeltaPercent(ov.grossProfitBase, ov.previous.grossProfitBase) : null
              }
              loading={overviewQuery.isLoading}
              valueTone="text-b2-accent"
            />
            <StatsKpiCard
              label="订单数"
              value={ov ? ov.orderCount.toLocaleString("zh-CN") : "—"}
              subtitle={ov ? `商品件数 ${ov.orderUnits.toLocaleString("zh-CN")}` : undefined}
              deltaPercent={ov ? computeDeltaPercent(ov.orderCount, ov.previous.orderCount) : null}
              loading={overviewQuery.isLoading}
            />
            <StatsKpiCard
              label="物流运费支出"
              value={ov ? `¥${formatMoney(ov.freightBase)}` : "—"}
              subtitle={ov ? `附加费 ¥${formatMoney(ov.extraCostBase)}` : undefined}
              deltaPercent={
                ov ? computeDeltaPercent(ov.freightBase, ov.previous.freightBase) : null
              }
              loading={overviewQuery.isLoading}
            />
            <StatsKpiCard
              label="全仓存货总货值"
              value={ov ? `¥${formatMoney(ov.inventoryTotalValueBase)}` : "—"}
              subtitle={
                ov ? `在手总量 ${ov.inventoryTotalQty.toLocaleString("zh-CN")} 件` : undefined
              }
              loading={overviewQuery.isLoading}
            />
          </div>

          {/* 经营收支趋势 SVG 折线图 */}
          <StatsTrendChart points={filledPoints} loading={trendsQuery.isLoading} />

          {/* 店铺占比 & 各仓存货货值双栏 */}
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
            <StatsBarBreakdown
              title="平台 / 店铺业绩占比"
              subtitle={
                shopsQuery.data
                  ? `总估算 GMV ¥${formatMoney(shopsQuery.data.totalGmvEstimateBase)} · ${shopsQuery.data.totalOrderCount} 单`
                  : undefined
              }
              items={shopBreakdownItems}
              emptyText="当前区间暂无店铺销售数据"
              loading={shopsQuery.isLoading}
              tone="cobalt"
            />
            <StatsBarBreakdown
              title="各仓存货货值分布"
              subtitle={
                inventoryQuery.data
                  ? `共 ${inventoryQuery.data.skuCount} 个仓库 SKU · 总货值 ¥${formatMoney(inventoryQuery.data.totalCostBase)}`
                  : undefined
              }
              items={warehouseBreakdownItems}
              emptyText="暂无存货成本估值快照"
              loading={inventoryQuery.isLoading}
              tone="sky"
            />
          </div>
        </div>
      ) : (
        <div className="space-y-5">
          {/* 4 卡履约与采购摘要 */}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <StatsKpiCard
              label="采购入库额"
              value={
                fulfillmentQuery.data
                  ? `¥${formatMoney(fulfillmentQuery.data.purchaseInBase)}`
                  : "—"
              }
              subtitle={
                fulfillmentQuery.data
                  ? `净采购额 ¥${formatMoney(fulfillmentQuery.data.netPurchaseBase)}`
                  : undefined
              }
              loading={fulfillmentQuery.isLoading}
            />
            <StatsKpiCard
              label="采购退货额"
              value={
                fulfillmentQuery.data
                  ? `¥${formatMoney(fulfillmentQuery.data.purchaseReturnBase)}`
                  : "—"
              }
              subtitle={
                fulfillmentQuery.data
                  ? `价差调账 ¥${formatMoney(fulfillmentQuery.data.priceAdjustBase)}`
                  : undefined
              }
              loading={fulfillmentQuery.isLoading}
            />
            <StatsKpiCard
              label="多包裹签收货件"
              value={
                fulfillmentQuery.data
                  ? fulfillmentQuery.data.shipmentsCompletedCount.toLocaleString("zh-CN")
                  : "—"
              }
              subtitle={
                fulfillmentQuery.data
                  ? `附加费用 ¥${formatMoney(fulfillmentQuery.data.extraCostBase)}`
                  : undefined
              }
              loading={fulfillmentQuery.isLoading}
            />
            <StatsKpiCard
              label="调拨完成单数"
              value={
                fulfillmentQuery.data
                  ? fulfillmentQuery.data.transfersCompletedCount.toLocaleString("zh-CN")
                  : "—"
              }
              subtitle={
                fulfillmentQuery.data
                  ? `累计调拨 ${fulfillmentQuery.data.transferItemsQty.toLocaleString("zh-CN")} 件`
                  : undefined
              }
              loading={fulfillmentQuery.isLoading}
            />
          </div>

          {/* Top SKU 排行表 */}
          <div className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <SectionTitle
                note={
                  dimension === "PLATFORM_SKU"
                    ? "按平台商品 SKU 统计订单销量与金额"
                    : "按内部 SKU 统计销售成本与调账"
                }
              >
                Top SKU 排行
              </SectionTitle>
              <div className="flex flex-wrap items-center gap-3">
                <div className="flex items-center gap-2">
                  <span className="text-b2-muted text-xs font-medium">统计维度</span>
                  <SegmentedControl<StatsSkuDimension>
                    options={[
                      { value: "PLATFORM_SKU", label: "平台 SKU 销量" },
                      { value: "SKU", label: "内部 SKU 成本" },
                    ]}
                    value={dimension}
                    onChange={(nextDim) =>
                      updateSearch({
                        dimension: nextDim,
                        sort: nextDim === "SKU" ? "cogs" : "revenue",
                      })
                    }
                  />
                </div>
                <div className="bg-b2-line hidden h-5 w-px sm:block" aria-hidden="true" />
                <div className="flex items-center gap-2">
                  <span className="text-b2-muted text-xs font-medium">排序</span>
                  <SegmentedControl<StatsSkuSort>
                    options={[
                      { value: "revenue", label: "按营收" },
                      { value: "qty", label: "按销量" },
                      { value: "cogs", label: "按 COGS" },
                    ]}
                    value={sort}
                    onChange={(nextSort) => updateSearch({ sort: nextSort })}
                  />
                </div>
              </div>
            </div>
            <B2Table<StatsTopSkuItem>
              columns={[
                {
                  key: "skuKey",
                  header: dimension === "PLATFORM_SKU" ? "平台 SKU" : "内部 SKU",
                  cell: (row) => (
                    <span className="font-mono text-xs font-medium">{row.skuKey}</span>
                  ),
                },
                {
                  key: "salesQty",
                  header: "数量",
                  className: "text-right",
                  cell: (row) => <span className="font-mono">{row.salesQty}</span>,
                },
                {
                  key: "revenueBase",
                  header: "估算营收 (CNY)",
                  className: "text-right",
                  cell: (row) => <span className="font-mono">¥{formatMoney(row.revenueBase)}</span>,
                },
                {
                  key: "cogsBase",
                  header: "COGS (CNY)",
                  className: "text-right",
                  cell: (row) => <span className="font-mono">¥{formatMoney(row.cogsBase)}</span>,
                },
                {
                  key: "adjustBase",
                  header: "成本调账 (CNY)",
                  className: "text-right",
                  cell: (row) => <span className="font-mono">¥{formatMoney(row.adjustBase)}</span>,
                },
              ]}
              data={topSkusQuery.data?.items ?? []}
              loading={topSkusQuery.isLoading}
              error={topSkusQuery.error as Error | null}
              rowKey={(row) => `${dimension}:${row.skuKey}`}
              emptyText="当前区间暂无 SKU 统计数据"
            />
          </div>

          {/* 实时存货估值明细表 */}
          <div className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <SectionTitle note={`共 ${inventoryQuery.data?.items.total ?? 0} 条`}>
                实时存货成本估值明细
              </SectionTitle>
              <Input
                className="h-9 w-44 font-mono text-xs"
                placeholder="按仓库编码筛选"
                value={warehouseInput}
                onChange={(e) => {
                  setWarehouseInput(e.target.value)
                  setInvPage(0)
                }}
              />
            </div>
            <B2Table<StatsInventoryValuationItem>
              columns={[
                {
                  key: "warehouseCode",
                  header: "仓库",
                  cell: (s) => <span className="font-mono text-xs">{s.warehouseCode}</span>,
                },
                {
                  key: "skuCode",
                  header: "SKU",
                  cell: (s) => <span className="font-mono text-xs font-medium">{s.skuCode}</span>,
                },
                {
                  key: "onHandQty",
                  header: "在手数量",
                  className: "text-right",
                  cell: (s) => <span className="font-mono">{s.onHandQty}</span>,
                },
                {
                  key: "totalCostBase",
                  header: "存货总货值 (CNY)",
                  className: "text-right",
                  cell: (s) => <span className="font-mono">¥{formatMoney(s.totalCostBase)}</span>,
                },
                {
                  key: "movingAvgUnitCost",
                  header: "移动加权单价",
                  className: "text-right",
                  cell: (s) => (
                    <span className="font-mono text-xs">{s.movingAvgUnitCost.toFixed(4)}</span>
                  ),
                },
                {
                  key: "lastLedgerSeq",
                  header: "凭证序号",
                  className: "text-right",
                  cell: (s) => <span className="font-mono text-xs">#{s.lastLedgerSeq}</span>,
                },
                {
                  key: "lastEventAt",
                  header: "更新时间",
                  cell: (s) => (
                    <span className="whitespace-nowrap font-mono text-xs">
                      {formatDateTime(s.lastEventAt)}
                    </span>
                  ),
                },
              ]}
              data={inventoryQuery.data?.items.content ?? []}
              loading={inventoryQuery.isLoading}
              error={inventoryQuery.error as Error | null}
              pagination={{
                page: invPage,
                size: invSize,
                total: inventoryQuery.data?.items.total ?? 0,
                onPageChange: setInvPage,
                onSizeChange: (nextSize) => {
                  setInvSize(nextSize)
                  setInvPage(0)
                },
              }}
              rowKey={(s) => `${s.warehouseCode}:${s.skuCode}`}
              emptyText="暂无存货成本估值记录"
            />
          </div>
        </div>
      )}
    </div>
  )
}
