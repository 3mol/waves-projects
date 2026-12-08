import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { B2Badge, B2ErrorCard, B2PageHeader, B2Table, SectionTitle } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import {
  useCentralInventoryList,
  useLogicalInventoryFlowList,
  useLogicalInventoryList,
  useReconcileChannelInventory,
  useSellableInventoryList,
} from "@/lib/queries/use-inventory"
import {
  type CentralInventoryResponse,
  ChannelRecalcTriggerReasonLabels,
  type LogicalInventoryFlowResponse,
  type LogicalInventoryResponse,
  type LogicalStockMode,
  type SellableInventorySnapshotResponse,
  type SellableStockSource,
} from "@/lib/schemas/inventory"
import { paginationSearchSchema } from "@/lib/search"
import { cn, formatDateTime } from "@/lib/utils"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import {
  AlertTriangleIcon,
  ChevronDownIcon,
  ChevronRightIcon,
  RefreshCwIcon,
  SearchIcon,
} from "lucide-react"
import { Fragment, useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const channelStockSearchSchema = paginationSearchSchema.extend({
  tab: z.enum(["central", "logical", "sellable"]).optional(),
  skuCode: z.string().optional(),
  shopCode: z.string().optional(),
  scopeKey: z.string().optional(),
  platformSku: z.string().optional(),
  regions: z.string().optional(),
  warehouses: z.string().optional(),
})

export const Route = createFileRoute("/_authed/inventory/channel-stock/")({
  validateSearch: channelStockSearchSchema,
  component: ChannelStockPage,
})

const MODE_LABELS: Record<LogicalStockMode, string> = {
  DISABLED: "不开启",
  EXCLUSIVE: "店铺独占",
  SHARED_POOL: "共享池",
}

const SOURCE_LABELS: Record<SellableStockSource, string> = {
  CENTRAL: "中央库存",
  LOGICAL: "逻辑库存",
}

function splitCsv(raw?: string): string[] {
  if (!raw) return []
  return raw
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean)
}

function ChannelStockPage() {
  const search = Route.useSearch()
  const navigate = useNavigate()
  const activeTab = search.tab ?? "central"

  const [skuInput, setSkuInput] = useState(search.skuCode ?? "")
  const [shopInput, setShopInput] = useState(search.shopCode ?? "")
  const [scopeInput, setScopeInput] = useState(search.scopeKey ?? "")
  const [platformSkuInput, setPlatformSkuInput] = useState(search.platformSku ?? "")
  const [regionsInput, setRegionsInput] = useState(search.regions ?? "")
  const [warehousesInput, setWarehousesInput] = useState(search.warehouses ?? "")

  const [expandedSkus, setExpandedSkus] = useState<Set<string>>(new Set())
  const [flowPage, setFlowPage] = useState(0)
  const [flowSize, setFlowSize] = useState(10)
  const [sellablePage, setSellablePage] = useState(0)
  const [sellableSize, setSellableSize] = useState(20)

  const centralQuery = useCentralInventoryList(
    {
      skuCode: search.skuCode,
      warehouseRegions: splitCsv(search.regions),
      warehouseCodes: splitCsv(search.warehouses),
    },
    activeTab === "central",
  )

  const logicalQuery = useLogicalInventoryList(
    {
      shopCode: search.shopCode,
      skuCode: search.skuCode,
      scopeKey: search.scopeKey,
    },
    activeTab === "logical",
  )

  const flowQuery = useLogicalInventoryFlowList(
    flowPage,
    flowSize,
    {
      shopCode: search.shopCode,
      skuCode: search.skuCode,
    },
    activeTab === "logical",
  )

  const sellableQuery = useSellableInventoryList(
    sellablePage,
    sellableSize,
    {
      shopCode: search.shopCode,
      skuCode: search.skuCode,
      platformSku: search.platformSku,
    },
    activeTab === "sellable",
  )

  const reconcileMutation = useReconcileChannelInventory()

  function updateSearch(patch: Partial<z.infer<typeof channelStockSearchSchema>>) {
    setFlowPage(0)
    setSellablePage(0)
    void navigate({
      to: ".",
      search: (prev) => ({
        ...prev,
        ...patch,
        page: undefined,
      }),
    })
  }

  function toggleExpand(skuCode: string) {
    setExpandedSkus((prev) => {
      const next = new Set(prev)
      if (next.has(skuCode)) next.delete(skuCode)
      else next.add(skuCode)
      return next
    })
  }

  async function handleReconcile(params: {
    skuCode?: string
    shopCode?: string
    forceReport: boolean
    label: string
  }) {
    try {
      const res = await reconcileMutation.mutateAsync({
        skuCode: params.skuCode,
        shopCode: params.shopCode,
        forceReport: params.forceReport,
      })
      toast.success(
        `${params.label}完成：重算 ${res.recalculatedSkus}/${res.triggeredSkus} SKU，派发 ${res.dispatchedReports} 条上报，剪枝跳过 ${res.skippedReports} 条`,
      )
      if (res.failedSkus.length > 0) {
        toast.warning(`以下 SKU 重算失败：${res.failedSkus.join(", ")}`)
      }
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : `${params.label}失败`)
    }
  }

  return (
    <div className="space-y-4">
      <B2PageHeader
        title="渠道库存与可售监控"
        actions={
          <PermissionGate permission="inventory:channel:reconcile">
            <Button
              size="sm"
              disabled={reconcileMutation.isPending}
              onClick={() =>
                void handleReconcile({
                  forceReport: true,
                  label: "全量强制对账重推",
                })
              }
            >
              <RefreshCwIcon
                className={cn("mr-1.5 size-3.5", reconcileMutation.isPending && "animate-spin")}
              />
              全量强制对账重推
            </Button>
          </PermissionGate>
        }
      />

      {/* Tab 导航栏 */}
      <div className="border-b2-line flex flex-wrap items-center gap-2 border-b pb-3">
        {(
          [
            { key: "central", label: "中央库存（物理汇聚）" },
            { key: "logical", label: "逻辑库存与流水" },
            { key: "sellable", label: "平台可售与对账" },
          ] as const
        ).map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => updateSearch({ tab: t.key })}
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

      {/* Tab 1 · 中央库存 */}
      {activeTab === "central" && (
        <div className="space-y-4">
          <form
            className="flex flex-wrap items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({
                skuCode: skuInput.trim() || undefined,
                regions: regionsInput.trim() || undefined,
                warehouses: warehousesInput.trim() || undefined,
              })
            }}
          >
            <Input
              className="w-44"
              value={skuInput}
              onChange={(e) => setSkuInput(e.target.value)}
              placeholder="SKU 编码"
            />
            <Input
              className="w-44"
              value={regionsInput}
              onChange={(e) => setRegionsInput(e.target.value)}
              placeholder="区域 (如 NA,EU)"
            />
            <Input
              className="w-48"
              value={warehousesInput}
              onChange={(e) => setWarehousesInput(e.target.value)}
              placeholder="仓库编码 (如 WH-US-1)"
            />
            <Button type="submit" size="sm" variant="outline">
              <SearchIcon className="mr-1.5 size-3.5" />
              查询范围
            </Button>
          </form>

          {centralQuery.error ? (
            <B2ErrorCard message={String(centralQuery.error)} />
          ) : centralQuery.isLoading ? (
            <div className="rounded-xl border bg-card p-6 text-sm text-muted-foreground">
              加载中央库存中...
            </div>
          ) : (centralQuery.content ?? []).length === 0 ? (
            <div className="rounded-xl border bg-card p-6 text-sm text-muted-foreground">
              当前筛选范围内暂无物理仓库存记录
            </div>
          ) : (
            <div className="overflow-x-auto rounded-xl border bg-card">
              <table className="w-full text-sm">
                <thead className="bg-muted/40 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="w-9 px-3 py-2.5" />
                    <th className="px-3 py-2.5">产品 SKU</th>
                    <th className="px-3 py-2.5">范围指纹 (scopeKey)</th>
                    <th className="px-3 py-2.5 text-right">中央可用总计</th>
                    <th className="px-3 py-2.5 text-right">待发锁定</th>
                    <th className="px-3 py-2.5 text-right">在途</th>
                    <th className="px-3 py-2.5 text-right">不可用</th>
                    <th className="px-3 py-2.5 text-right">覆盖启用仓数</th>
                  </tr>
                </thead>
                <tbody className="divide-y">
                  {(centralQuery.content ?? []).map((row: CentralInventoryResponse) => {
                    const expanded = expandedSkus.has(row.skuCode)
                    return (
                      <Fragment key={row.skuCode}>
                        <tr className="hover:bg-muted/30">
                          <td className="px-3 py-2.5 text-muted-foreground">
                            <button
                              type="button"
                              aria-expanded={expanded}
                              aria-label={
                                expanded
                                  ? `收起 ${row.skuCode} 仓别明细`
                                  : `展开 ${row.skuCode} 仓别明细`
                              }
                              className="inline-flex items-center justify-center rounded p-0.5 hover:bg-muted"
                              onClick={() => toggleExpand(row.skuCode)}
                            >
                              {expanded ? (
                                <ChevronDownIcon className="size-4" />
                              ) : (
                                <ChevronRightIcon className="size-4" />
                              )}
                            </button>
                          </td>
                          <td className="px-3 py-2.5 font-mono text-xs">
                            <DocRef type="sku" code={row.skuCode} />
                          </td>
                          <td className="px-3 py-2.5 font-mono text-xs text-muted-foreground">
                            {row.scopeKey}
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono font-semibold text-emerald-700">
                            {row.centralAvailableQty}
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono">{row.totalLockedQty}</td>
                          <td className="px-3 py-2.5 text-right font-mono">
                            {row.totalInTransitQty}
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono">
                            {row.totalUnavailableQty}
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono">
                            {row.warehouses.length}
                          </td>
                        </tr>
                        {expanded && (
                          <tr className="bg-muted/20">
                            <td colSpan={8} className="px-6 py-3">
                              <div className="rounded-lg border bg-background overflow-x-auto">
                                <table className="w-full text-xs">
                                  <thead className="bg-muted/40 text-left text-muted-foreground">
                                    <tr>
                                      <th className="px-3 py-2">仓库编码</th>
                                      <th className="px-3 py-2">仓库名称</th>
                                      <th className="px-3 py-2">区域</th>
                                      <th className="px-3 py-2 text-right">可用</th>
                                      <th className="px-3 py-2 text-right">锁定</th>
                                      <th className="px-3 py-2 text-right">在途</th>
                                      <th className="px-3 py-2 text-right">不可用</th>
                                    </tr>
                                  </thead>
                                  <tbody className="divide-y">
                                    {row.warehouses.map((wh) => (
                                      <tr key={wh.warehouseCode}>
                                        <td className="px-3 py-1.5 font-mono">
                                          {wh.warehouseCode}
                                        </td>
                                        <td className="px-3 py-1.5">{wh.warehouseName}</td>
                                        <td className="px-3 py-1.5 font-mono">
                                          {wh.regionCode ?? "—"}
                                        </td>
                                        <td className="px-3 py-1.5 text-right font-mono">
                                          {wh.availableQty}
                                        </td>
                                        <td className="px-3 py-1.5 text-right font-mono">
                                          {wh.lockedQty}
                                        </td>
                                        <td className="px-3 py-1.5 text-right font-mono">
                                          {wh.inTransitQty}
                                        </td>
                                        <td className="px-3 py-1.5 text-right font-mono">
                                          {wh.unavailableQty}
                                        </td>
                                      </tr>
                                    ))}
                                  </tbody>
                                </table>
                              </div>
                            </td>
                          </tr>
                        )}
                      </Fragment>
                    )
                  })}
                </tbody>
              </table>
              {centralQuery.pagination && centralQuery.total > centralQuery.size && (
                <div className="flex items-center justify-between border-t px-4 py-2 text-xs text-muted-foreground">
                  <span>共 {centralQuery.total} 个 SKU</span>
                  <div className="flex items-center gap-2">
                    <Button
                      size="sm"
                      variant="outline"
                      disabled={centralQuery.page <= 0}
                      onClick={() => centralQuery.setPage(centralQuery.page - 1)}
                    >
                      上一页
                    </Button>
                    <span>第 {centralQuery.page + 1} 页</span>
                    <Button
                      size="sm"
                      variant="outline"
                      disabled={(centralQuery.page + 1) * centralQuery.size >= centralQuery.total}
                      onClick={() => centralQuery.setPage(centralQuery.page + 1)}
                    >
                      下一页
                    </Button>
                  </div>
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {/* Tab 2 · 逻辑库存与流水 */}
      {activeTab === "logical" && (
        <div className="space-y-5">
          <form
            className="flex flex-wrap items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              updateSearch({
                shopCode: shopInput.trim().toUpperCase() || undefined,
                skuCode: skuInput.trim() || undefined,
                scopeKey: scopeInput.trim() || undefined,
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
              className="w-40"
              value={skuInput}
              onChange={(e) => setSkuInput(e.target.value)}
              placeholder="SKU 编码"
            />
            <Input
              className="w-48"
              value={scopeInput}
              onChange={(e) => setScopeInput(e.target.value)}
              placeholder="分池 scopeKey"
            />
            <Button type="submit" size="sm" variant="outline">
              <SearchIcon className="mr-1.5 size-3.5" />
              筛选
            </Button>
          </form>

          <div>
            <SectionTitle note="同一 scopeKey 分池内严格满足 sum(allocatedQty) <= centralQty">
              逻辑库存分配台账
            </SectionTitle>
            <B2Table<LogicalInventoryResponse>
              columns={[
                {
                  key: "shopCode",
                  header: "店铺",
                  cell: (r) => <span className="font-mono text-xs font-medium">{r.shopCode}</span>,
                },
                {
                  key: "skuCode",
                  header: "SKU",
                  cell: (r) => <DocRef type="sku" code={r.skuCode} />,
                },
                {
                  key: "scopeKey",
                  header: "分池标识",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">{r.scopeKey}</span>
                  ),
                },
                {
                  key: "logicalMode",
                  header: "分配模式",
                  cell: (r) => <B2Badge status={r.logicalMode} labels={MODE_LABELS} />,
                },
                {
                  key: "centralQty",
                  header: "池中央库存",
                  className: "text-right",
                  cell: (r) => <span className="font-mono text-xs">{r.centralQty}</span>,
                },
                {
                  key: "allocatedQty",
                  header: "已分配逻辑库存",
                  className: "text-right",
                  cell: (r) => (
                    <span className="font-mono text-xs font-semibold text-blue-700">
                      {r.allocatedQty}
                    </span>
                  ),
                },
                {
                  key: "ratioNormalized",
                  header: "比例归一化",
                  cell: (r) =>
                    r.ratioNormalized ? (
                      <B2Badge status="EXCEPTION" labels={{ EXCEPTION: "已归一化 (S > 1)" }} />
                    ) : (
                      <span className="text-xs text-muted-foreground">正常</span>
                    ),
                },
                {
                  key: "calcVersion",
                  header: "计算版本号",
                  className: "text-right",
                  cell: (r) => <span className="font-mono text-xs">v{r.calcVersion}</span>,
                },
                {
                  key: "updatedAt",
                  header: "更新时间",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {r.updatedAt ? formatDateTime(r.updatedAt) : "—"}
                    </span>
                  ),
                },
              ]}
              data={logicalQuery.content ?? []}
              loading={logicalQuery.isLoading}
              error={logicalQuery.error as Error | null}
              pagination={logicalQuery.pagination}
              rowKey={(r) => `${r.shopCode}:${r.skuCode}`}
              emptyText="暂无逻辑库存分配记录"
            />
          </div>

          <div>
            <SectionTitle note="Append-only 逻辑库存每次变动审计流水">
              逻辑库存变动流水
            </SectionTitle>
            <B2Table<LogicalInventoryFlowResponse>
              columns={[
                {
                  key: "createdAt",
                  header: "变更时间",
                  cell: (r) => (
                    <span className="font-mono text-xs whitespace-nowrap">
                      {r.createdAt ? formatDateTime(r.createdAt) : "—"}
                    </span>
                  ),
                },
                {
                  key: "shopCode",
                  header: "店铺",
                  cell: (r) => <span className="font-mono text-xs">{r.shopCode}</span>,
                },
                {
                  key: "skuCode",
                  header: "SKU",
                  cell: (r) => <DocRef type="sku" code={r.skuCode} />,
                },
                {
                  key: "delta",
                  header: "变更 (前 → 后)",
                  cell: (r) => (
                    <span className="font-mono text-xs">
                      {r.qtyBefore} → {r.qtyAfter}{" "}
                      <span className={r.delta >= 0 ? "text-emerald-700" : "text-red-600"}>
                        ({r.delta >= 0 ? `+${r.delta}` : r.delta})
                      </span>
                    </span>
                  ),
                },
                {
                  key: "centralQty",
                  header: "中央库存",
                  className: "text-right",
                  cell: (r) => <span className="font-mono text-xs">{r.centralQty}</span>,
                },
                {
                  key: "triggerReason",
                  header: "触发源",
                  cell: (r) => (
                    <span className="text-xs">
                      {ChannelRecalcTriggerReasonLabels[r.triggerReason] ?? r.triggerReason}
                    </span>
                  ),
                },
                {
                  key: "referenceCode",
                  header: "关联单据",
                  cell: (r) => (
                    <span className="font-mono text-xs text-muted-foreground">
                      {r.referenceCode ?? "—"}
                    </span>
                  ),
                },
              ]}
              data={flowQuery.data?.content ?? []}
              loading={flowQuery.isLoading}
              error={flowQuery.error as Error | null}
              pagination={
                flowQuery.data
                  ? {
                      page: flowPage,
                      size: flowSize,
                      total: flowQuery.data.total,
                      onPageChange: setFlowPage,
                      onSizeChange: (nextSize) => {
                        setFlowPage(0)
                        setFlowSize(nextSize)
                      },
                    }
                  : undefined
              }
              rowKey={(r) => String(r.id ?? `${r.shopCode}:${r.skuCode}:${r.createdAt ?? ""}`)}
              emptyText="暂无逻辑库存变更流水"
            />
          </div>
        </div>
      )}

      {/* Tab 3 · 平台可售与对账 */}
      {activeTab === "sellable" && (
        <div className="space-y-4">
          {(sellableQuery.data?.crossPoolWarnings.length ?? 0) > 0 && (
            <div className="rounded-xl border border-amber-200 bg-amber-50/80 px-4 py-3 text-xs text-amber-900 space-y-1">
              <div className="flex items-center gap-1.5 font-semibold">
                <AlertTriangleIcon className="size-4 text-amber-600" />
                跨池物理仓重叠预警
              </div>
              {sellableQuery.data?.crossPoolWarnings.map((w) => (
                <div key={`${w.scopeKeyA}::${w.scopeKeyB}`} className="font-mono">
                  [{w.scopeKeyA}]（{w.shopCodesA.join(", ")}）与 [{w.scopeKeyB}]（
                  {w.shopCodesB.join(", ")}）重叠仓：{w.overlappingWarehouseCodes.join(", ")}
                </div>
              ))}
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2">
            <form
              className="flex flex-wrap items-center gap-2"
              onSubmit={(e) => {
                e.preventDefault()
                updateSearch({
                  shopCode: shopInput.trim().toUpperCase() || undefined,
                  skuCode: skuInput.trim() || undefined,
                  platformSku: platformSkuInput.trim() || undefined,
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
                className="w-40"
                value={skuInput}
                onChange={(e) => setSkuInput(e.target.value)}
                placeholder="SKU 编码"
              />
              <Input
                className="w-44"
                value={platformSkuInput}
                onChange={(e) => setPlatformSkuInput(e.target.value)}
                placeholder="平台 SKU"
              />
              <Button type="submit" size="sm" variant="outline">
                <SearchIcon className="mr-1.5 size-3.5" />
                筛选
              </Button>
            </form>

            {search.shopCode && (
              <PermissionGate permission="inventory:channel:reconcile">
                <Button
                  size="sm"
                  variant="outline"
                  disabled={reconcileMutation.isPending}
                  onClick={() =>
                    void handleReconcile({
                      shopCode: search.shopCode,
                      forceReport: true,
                      label: `店铺 ${search.shopCode} 强制重推`,
                    })
                  }
                >
                  强制重推店铺 ({search.shopCode})
                </Button>
              </PermissionGate>
            )}
          </div>

          <B2Table<SellableInventorySnapshotResponse>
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
                key: "sellableSource",
                header: "口径",
                cell: (r) => <B2Badge status={r.sellableSource} labels={SOURCE_LABELS} />,
              },
              {
                key: "calcQty",
                header: "基础 - 安全 = 可售",
                className: "text-right",
                cell: (r) => (
                  <span className="font-mono text-xs">
                    {r.baseQty} - {r.safetyStock} ={" "}
                    <strong className="text-emerald-700">{r.sellableQty}</strong>
                  </span>
                ),
              },
              {
                key: "lastDispatchedQty",
                header: "最近派发数 / 版本",
                className: "text-right",
                cell: (r) => (
                  <span className="font-mono text-xs">
                    {r.lastDispatchedQty ?? "—"} (v{r.reportVersion})
                  </span>
                ),
              },
              {
                key: "lastCalculatedAt",
                header: "计算时间",
                cell: (r) => (
                  <span className="font-mono text-xs text-muted-foreground">
                    {formatDateTime(r.lastCalculatedAt)}
                  </span>
                ),
              },
              {
                key: "actions",
                header: "操作",
                className: "text-right",
                cell: (r) => (
                  <PermissionGate permission="inventory:channel:reconcile">
                    <Button
                      size="sm"
                      variant="ghost"
                      disabled={reconcileMutation.isPending}
                      onClick={() =>
                        void handleReconcile({
                          skuCode: r.skuCode,
                          forceReport: true,
                          label: `SKU ${r.skuCode} 强制重推`,
                        })
                      }
                    >
                      强制重推
                    </Button>
                  </PermissionGate>
                ),
              },
            ]}
            data={sellableQuery.data?.snapshots.content ?? []}
            loading={sellableQuery.isLoading}
            error={sellableQuery.error as Error | null}
            pagination={
              sellableQuery.data
                ? {
                    page: sellablePage,
                    size: sellableSize,
                    total: sellableQuery.data.snapshots.total,
                    onPageChange: setSellablePage,
                    onSizeChange: (nextSize) => {
                      setSellablePage(0)
                      setSellableSize(nextSize)
                    },
                  }
                : undefined
            }
            rowKey={(r) => `${r.shopCode}:${r.platformSku}`}
            emptyText="暂无可售库存计算快照"
          />
        </div>
      )}
    </div>
  )
}
