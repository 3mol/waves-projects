import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { B2Badge, B2PageHeader, FilterChips, KpiCard } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { DraftPoolConfirmDialog } from "@/features/purchase/draft-pool-confirm-dialog"
import { ApiError } from "@/lib/api/client"
import {
  discardPurchaseDraftPool,
  removeDraftPoolItem,
  updateDraftPoolItemQuantity,
} from "@/lib/api/purchase"
import { usePurchaseDraftPoolList, usePurchaseDraftPoolStats } from "@/lib/queries/use-purchase"
import type { PurchaseDraftPoolStatus } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ExternalLinkIcon, Trash2Icon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/purchase/draft-pool/")({
  component: PurchaseDraftPoolPage,
})

const STATUS_FILTERS: { label: string; status?: PurchaseDraftPoolStatus }[] = [
  { label: "待确认（OPEN）", status: "OPEN" },
  { label: "已转正式单", status: "CONVERTED" },
  { label: "已关闭", status: "DISCARDED" },
  { label: "全部" },
]

const STATUS_LABEL: Record<PurchaseDraftPoolStatus, string> = {
  OPEN: "临时待确认",
  CONVERTED: "已转正式单",
  DISCARDED: "已关闭",
}

function PurchaseDraftPoolPage() {
  const queryClient = useQueryClient()
  const [activeFilter, setActiveFilter] = useState(0)
  const [keyword, setKeyword] = useState("")
  const [confirmDraftCode, setConfirmDraftCode] = useState<string | undefined>(undefined)
  const [qtyDrafts, setQtyDrafts] = useState<Record<string, number>>({})
  const [busyKey, setBusyKey] = useState<string | null>(null)

  const status = STATUS_FILTERS[activeFilter]?.status
  const { content, pagination, setPage, isLoading, error } = usePurchaseDraftPoolList({
    status,
    keyword: keyword.trim() || undefined,
  })
  const stats = usePurchaseDraftPoolStats()

  async function invalidateAll() {
    await queryClient.invalidateQueries({ queryKey: ["purchase-draft-pool"] })
  }

  async function handleSaveQty(draftCode: string, skuCode: string, fallbackQty: number) {
    const k = `${draftCode}|${skuCode}`
    const nextQty = Math.max(1, qtyDrafts[k] ?? fallbackQty)
    setBusyKey(k)
    try {
      await updateDraftPoolItemQuantity(draftCode, skuCode, nextQty)
      toast.success(`已更新 ${skuCode} 拟采数量为 ${nextQty}（阶梯价已重算）`)
      await invalidateAll()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setBusyKey(null)
    }
  }

  async function handleRemoveItem(draftCode: string, skuCode: string) {
    const k = `${draftCode}|${skuCode}|del`
    setBusyKey(k)
    try {
      await removeDraftPoolItem(draftCode, skuCode)
      toast.success(`已从 ${draftCode} 移除 ${skuCode}`)
      await invalidateAll()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setBusyKey(null)
    }
  }

  async function handleDiscard(draftCode: string) {
    setBusyKey(draftCode)
    try {
      await discardPurchaseDraftPool(draftCode, "人工关闭")
      toast.success(`已关闭临时单 ${draftCode}`)
      await invalidateAll()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setBusyKey(null)
    }
  }

  return (
    <div className="space-y-4">
      <B2PageHeader
        title="采购草稿池"
        actions={
          <span className="text-muted-foreground text-xs">
            全仓可用库存 &gt; {stats.data?.stockWarnThreshold ?? 10}（
            <code className="font-mono">WAVES_PURCHASE_STOCK_WARN_THRESHOLD</code>
            ）时转正式采购单需二次确认
          </span>
        }
      />

      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <KpiCard emoji="🧺" label="临时待确认" value={stats.data?.byStatus.OPEN ?? 0} />
        <KpiCard emoji="✅" label="已转正式单" value={stats.data?.byStatus.CONVERTED ?? 0} />
        <KpiCard emoji="🗂️" label="已关闭" value={stats.data?.byStatus.DISCARDED ?? 0} />
        <KpiCard emoji="⚠️" label="高库存阈值 (N)" value={stats.data?.stockWarnThreshold ?? 10} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={activeFilter}
          onChange={(idx) => {
            setActiveFilter(idx)
            setPage(0)
          }}
        />
        <Input
          value={keyword}
          onChange={(e) => {
            setKeyword(e.target.value)
            setPage(0)
          }}
          placeholder="搜索草稿号 / 供应商 / SKU / 来源销售单…"
          className="h-8 w-72 text-xs"
        />
      </div>

      {isLoading ? (
        <div className="text-muted-foreground rounded-lg border py-12 text-center text-sm">
          加载中…
        </div>
      ) : error ? (
        <div className="text-destructive rounded-lg border py-12 text-center text-sm">
          加载失败：{error instanceof Error ? error.message : String(error)}
        </div>
      ) : !content || content.length === 0 ? (
        <div className="text-muted-foreground rounded-lg border py-12 text-center text-sm">
          当前筛选下暂无采购草稿池临时单
        </div>
      ) : (
        <div className="space-y-3">
          {content.map((pool) => {
            const activeSources = pool.sources.filter((s) => s.status === "ACTIVE")
            const distinctOrderCodes = Array.from(
              new Set(
                activeSources
                  .filter((s) => s.sourceType === "SALES_ORDER")
                  .map((s) => s.sourceCode),
              ),
            )
            return (
              <div key={pool.draftCode} className="bg-card rounded-lg border p-4">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-sm font-semibold">{pool.draftCode}</span>
                      <B2Badge status={pool.status} labels={STATUS_LABEL} />
                      <span className="text-sm font-medium">{pool.supplierName}</span>
                      <span className="text-muted-foreground font-mono text-xs">
                        ({pool.supplierCode} · {pool.currencyCode})
                      </span>
                    </div>
                    <div className="text-muted-foreground flex flex-wrap items-center gap-x-3 gap-y-1 text-xs">
                      <span>
                        共 {pool.items.length} 个 SKU · 合计 {pool.totalPlannedQuantity} 件 · 预估{" "}
                        <strong className="text-foreground font-mono">
                          {pool.currencyCode} {formatMoney(pool.estimatedTotalAmount)}
                        </strong>
                      </span>
                      {distinctOrderCodes.length > 0 && (
                        <span className="inline-flex flex-wrap items-center gap-1">
                          来源订单：
                          {distinctOrderCodes.slice(0, 5).map((so) => (
                            <Link
                              key={so}
                              to="/orders/sales-orders/$code"
                              params={{ code: so }}
                              className="text-primary font-mono hover:underline"
                            >
                              {so}
                            </Link>
                          ))}
                          {distinctOrderCodes.length > 5 && (
                            <span>等 {distinctOrderCodes.length} 单</span>
                          )}
                        </span>
                      )}
                      {pool.convertedPurchaseOrderCode && (
                        <span className="inline-flex items-center gap-1">
                          已转正式单：
                          <DocRef type="purchase-order" code={pool.convertedPurchaseOrderCode} />
                        </span>
                      )}
                    </div>
                  </div>

                  {pool.status === "OPEN" && (
                    <PermissionGate permission="purchase:order:write">
                      <div className="flex items-center gap-2">
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          disabled={busyKey === pool.draftCode}
                          onClick={() => void handleDiscard(pool.draftCode)}
                        >
                          关闭
                        </Button>
                        <Button
                          type="button"
                          size="sm"
                          onClick={() => setConfirmDraftCode(pool.draftCode)}
                        >
                          核查库存并转正式采购单
                        </Button>
                      </div>
                    </PermissionGate>
                  )}
                </div>

                {pool.items.length > 0 && (
                  <div className="mt-3 overflow-x-auto rounded border">
                    <table className="w-full text-xs">
                      <thead className="bg-muted/50 border-b">
                        <tr>
                          <th className="px-3 py-1.5 text-left font-semibold">SKU</th>
                          <th className="px-3 py-1.5 text-right font-semibold">订单需求</th>
                          <th className="px-3 py-1.5 text-right font-semibold">拟采购量</th>
                          <th className="px-3 py-1.5 text-right font-semibold">MOQ</th>
                          <th className="px-3 py-1.5 text-right font-semibold">阶梯单价</th>
                          <th className="px-3 py-1.5 text-right font-semibold">小计</th>
                          {pool.status === "OPEN" && (
                            <th className="w-24 px-3 py-1.5 text-right font-semibold">操作</th>
                          )}
                        </tr>
                      </thead>
                      <tbody className="divide-y">
                        {pool.items.map((item) => {
                          const key = `${pool.draftCode}|${item.skuCode}`
                          const editedQty = qtyDrafts[key] ?? item.plannedQuantity
                          return (
                            <tr key={item.skuCode}>
                              <td className="px-3 py-1.5">
                                <div className="flex items-center gap-1.5 font-mono">
                                  <span>{item.skuCode}</span>
                                  {item.sourceUrl && (
                                    <a
                                      href={item.sourceUrl}
                                      target="_blank"
                                      rel="noreferrer"
                                      className="text-primary hover:opacity-80"
                                      title="打开 1688 货源链接"
                                    >
                                      <ExternalLinkIcon className="size-3" />
                                    </a>
                                  )}
                                </div>
                              </td>
                              <td className="px-3 py-1.5 text-right font-mono">
                                {item.demandQuantity}
                              </td>
                              <td className="px-3 py-1.5 text-right">
                                {pool.status === "OPEN" ? (
                                  <div className="inline-flex items-center gap-1">
                                    <Input
                                      type="number"
                                      min={1}
                                      value={editedQty}
                                      onChange={(e) =>
                                        setQtyDrafts((prev) => ({
                                          ...prev,
                                          [key]: Math.max(1, Number(e.target.value) || 1),
                                        }))
                                      }
                                      className="h-6 w-16 text-right font-mono text-xs"
                                    />
                                    {editedQty !== item.plannedQuantity && (
                                      <Button
                                        type="button"
                                        variant="secondary"
                                        size="sm"
                                        className="h-6 px-2 text-[11px]"
                                        disabled={busyKey === key}
                                        onClick={() =>
                                          void handleSaveQty(
                                            pool.draftCode,
                                            item.skuCode,
                                            item.plannedQuantity,
                                          )
                                        }
                                      >
                                        保存
                                      </Button>
                                    )}
                                  </div>
                                ) : (
                                  <span className="font-mono">{item.plannedQuantity}</span>
                                )}
                              </td>
                              <td className="px-3 py-1.5 text-right font-mono">
                                {item.minOrderQuantity}
                              </td>
                              <td className="px-3 py-1.5 text-right font-mono">
                                {formatMoney(item.unitPrice)}
                              </td>
                              <td className="px-3 py-1.5 text-right font-mono font-medium">
                                {formatMoney(item.lineTotal)}
                              </td>
                              {pool.status === "OPEN" && (
                                <td className="px-3 py-1.5 text-right">
                                  <PermissionGate permission="purchase:order:write">
                                    <Button
                                      type="button"
                                      variant="ghost"
                                      size="sm"
                                      className="text-destructive h-6 px-1.5"
                                      disabled={busyKey === `${key}|del`}
                                      onClick={() =>
                                        void handleRemoveItem(pool.draftCode, item.skuCode)
                                      }
                                      title="移除该 SKU"
                                    >
                                      <Trash2Icon className="size-3.5" />
                                    </Button>
                                  </PermissionGate>
                                </td>
                              )}
                            </tr>
                          )
                        })}
                      </tbody>
                    </table>
                  </div>
                )}

                {pool.remark && (
                  <div className="text-muted-foreground mt-2 text-xs">备注：{pool.remark}</div>
                )}
              </div>
            )
          })}
        </div>
      )}

      {pagination && pagination.total > pagination.size && (
        <div className="flex items-center justify-end gap-2 text-xs">
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={pagination.page <= 0}
            onClick={() => setPage(pagination.page - 1)}
          >
            上一页
          </Button>
          <span>
            第 {pagination.page + 1} / {Math.max(1, Math.ceil(pagination.total / pagination.size))}{" "}
            页
          </span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={(pagination.page + 1) * pagination.size >= pagination.total}
            onClick={() => setPage(pagination.page + 1)}
          >
            下一页
          </Button>
        </div>
      )}

      <DraftPoolConfirmDialog
        open={Boolean(confirmDraftCode)}
        onOpenChange={(open) => {
          if (!open) setConfirmDraftCode(undefined)
        }}
        draftCode={confirmDraftCode}
      />
    </div>
  )
}
