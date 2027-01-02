import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import {
  ActionButton,
  B2Badge,
  B2PageHeader,
  B2Table,
  ConfirmActionButton,
  FilterChips,
  SectionTitle,
  auditTimeColumn,
} from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import {
  applyBlueAdjustment,
  applyManualRevaluation,
  closeCostAccountingPeriod,
  diffPriceSnapshots,
  rebuildCostProjection,
  verifyInventoryCostAuditChain,
} from "@/lib/api/inventory-cost"
import { createExportTask } from "@/lib/api/task"
import {
  useCostAccountingPeriods,
  useInventoryCostAuditList,
  useInventoryCostLedgerList,
  useInventoryCostPriceSnapshotList,
  useInventoryCostSnapshotList,
  useInventoryCostVarianceList,
  useTransferInTransitCostList,
} from "@/lib/queries/use-inventory-cost"
import {
  type AuditChainVerificationResponse,
  type CostAccountingPeriodResponse,
  type CostAdjustmentExecutionResponse,
  type CostAdjustmentMode,
  CostAdjustmentModeLabels,
  type CostSnapshotAllocationStrategy,
  type CostVarianceEntryResponse,
  type InventoryCostAuditLogResponse,
  type InventoryCostLedgerResponse,
  type InventoryCostPriceSnapshotResponse,
  type InventoryCostSnapshotResponse,
  type PriceSnapshotDiffResponse,
  type TransferInTransitCostResponse,
  previewProspectiveAdjustment,
} from "@/lib/schemas/inventory"
import { formatDate, formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/inventory/cost-ledger/")({
  component: InventoryCostLedgerPage,
})

const TABS = [
  { key: "snapshots", label: "实时成本快照" },
  { key: "ledgers", label: "成本凭证流水" },
  { key: "price-snapshots", label: "价格快照与差异" },
  { key: "audits", label: "审计链与关账" },
] as const

const ENTRY_TYPE_LABELS: Record<string, string> = {
  PURCHASE_INBOUND: "采购入库",
  SALES_OUTBOUND: "销售出库",
  PURCHASE_RETURN_OUT: "采退出库",
  TRANSFER_OUT: "调拨出库",
  TRANSFER_IN: "调拨入库",
  RETURN_INBOUND: "销退入库",
  STOCK_ADJUST_IN: "盘盈入库",
  STOCK_ADJUST_OUT: "盘亏出库",
  RED_REVERSAL: "红冲",
  BLUE_DEDUCTION: "蓝减",
  BLUE_SUPPLEMENT: "蓝补",
  MANUAL_REVALUATION: "人工重估",
}

const PERIOD_STATUS_LABELS: Record<string, string> = {
  OPEN: "开放",
  CLOSING: "关账中",
  CLOSED: "已关账",
}

const TRANSIT_STATUS_LABELS: Record<string, string> = {
  IN_TRANSIT: "在途",
  CAPITALIZED: "已资本化",
}

function InventoryCostLedgerPage() {
  const [tabIdx, setTabIdx] = useState(0)
  const [warehouseCode, setWarehouseCode] = useState("")
  const [skuCode, setSkuCode] = useState("")
  const [periodKey, setPeriodKey] = useState("")
  const activeTab = TABS[tabIdx]?.key ?? "snapshots"

  return (
    <div className="space-y-5">
      <B2PageHeader title="存货成本台账" />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <FilterChips items={TABS.map((t) => t.label)} active={tabIdx} onChange={setTabIdx} />
        <div className="flex flex-wrap items-center gap-2">
          <Input
            className="h-9 w-36 font-mono text-xs"
            placeholder="仓库编码"
            value={warehouseCode}
            onChange={(e) => setWarehouseCode(e.target.value)}
          />
          <Input
            className="h-9 w-36 font-mono text-xs"
            placeholder="SKU 编码"
            value={skuCode}
            onChange={(e) => setSkuCode(e.target.value)}
          />
          <Input
            className="h-9 w-28 font-mono text-xs"
            placeholder="期间 YYYY-MM"
            value={periodKey}
            onChange={(e) => setPeriodKey(e.target.value)}
          />
        </div>
      </div>

      {activeTab === "snapshots" && (
        <SnapshotsTab warehouseCode={warehouseCode} skuCode={skuCode} />
      )}
      {activeTab === "ledgers" && (
        <LedgersTab warehouseCode={warehouseCode} skuCode={skuCode} periodKey={periodKey} />
      )}
      {activeTab === "price-snapshots" && (
        <PriceSnapshotsTab warehouseCode={warehouseCode} skuCode={skuCode} periodKey={periodKey} />
      )}
      {activeTab === "audits" && <AuditsTab warehouseCode={warehouseCode} skuCode={skuCode} />}
    </div>
  )
}

function SnapshotsTab({ warehouseCode, skuCode }: { warehouseCode: string; skuCode: string }) {
  const queryClient = useQueryClient()
  const { content, pagination, isLoading, error } = useInventoryCostSnapshotList({
    warehouseCode: warehouseCode || undefined,
    skuCode: skuCode || undefined,
  })
  const [adjustTarget, setAdjustTarget] = useState<InventoryCostSnapshotResponse | null>(null)
  const [pendingKey, setPendingKey] = useState<string | null>(null)

  async function handleRebuild(s: InventoryCostSnapshotResponse) {
    const key = `${s.warehouseCode}-${s.skuCode}`
    setPendingKey(key)
    try {
      const res = await rebuildCostProjection({
        warehouseCode: s.warehouseCode,
        skuCode: s.skuCode,
        reasonCode: "MANUAL_REBUILD",
        reasonDetail: "前端台账触发事件重放重建投影",
        dryRun: false,
      })
      toast.success(`已重建投影 Epoch ${res.previousEpoch} → ${res.newEpoch}`)
      await queryClient.invalidateQueries({ queryKey: ["inventory-cost"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPendingKey(null)
    }
  }

  return (
    <div className="space-y-4">
      <B2Table<InventoryCostSnapshotResponse>
        columns={[
          {
            key: "warehouseCode",
            header: "仓库",
            cell: (s) => <span className="font-mono text-xs">{s.warehouseCode}</span>,
          },
          {
            key: "skuCode",
            header: "SKU",
            cell: (s) => <span className="font-mono text-xs">{s.skuCode}</span>,
          },
          {
            key: "onHandQty",
            header: "在手数量",
            className: "text-right",
            cell: (s) => <span className="font-mono">{s.onHandQty}</span>,
          },
          {
            key: "totalCostBase",
            header: "总成本(本位币)",
            className: "text-right",
            cell: (s) => <span className="font-mono">{formatMoney(s.totalCostBase)}</span>,
          },
          {
            key: "movingAvgUnitCost",
            header: "移动加权单价",
            className: "text-right",
            cell: (s) => (
              <span className="font-mono font-semibold">
                {Number(s.movingAvgUnitCost).toFixed(4)}
              </span>
            ),
          },
          {
            key: "version",
            header: "版本 / Epoch",
            cell: (s) => (
              <span className="font-mono text-xs text-muted-foreground">
                v{s.snapshotVersion} / E{s.projectionEpoch}
              </span>
            ),
          },
          {
            key: "lastCostChangeAt",
            header: "最后变动",
            cell: (s) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(s.lastCostChangeAt) || "—"}
              </span>
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "操作",
            className: "text-right",
            cell: (s) => (
              <PermissionGate permission="inventory:cost:adjust">
                <div className="flex justify-end gap-1">
                  <Button size="sm" variant="outline" onClick={() => setAdjustTarget(s)}>
                    调价/重估
                  </Button>
                  <ActionButton
                    label="重放"
                    pending={pendingKey === `${s.warehouseCode}-${s.skuCode}`}
                    disabled={pendingKey !== null}
                    onClick={() => handleRebuild(s)}
                  />
                </div>
              </PermissionGate>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(s) => `${s.warehouseCode}:${s.skuCode}`}
        emptyText="暂无存货成本快照"
      />

      {adjustTarget && (
        <CostAdjustmentDialog
          snapshot={adjustTarget}
          onClose={() => setAdjustTarget(null)}
          onApplied={async () => {
            await queryClient.invalidateQueries({ queryKey: ["inventory-cost"] })
            setAdjustTarget(null)
          }}
        />
      )}
    </div>
  )
}

function CostAdjustmentDialog({
  snapshot,
  onClose,
  onApplied,
}: {
  snapshot: InventoryCostSnapshotResponse
  onClose: () => void
  onApplied: () => Promise<void>
}) {
  const [kind, setKind] = useState<"BLUE_DEDUCTION" | "BLUE_SUPPLEMENT" | "MANUAL_REVALUATION">(
    "BLUE_DEDUCTION",
  )
  const [mode, setMode] = useState<CostAdjustmentMode>("PROSPECTIVE_CURRENT")
  const [strategy, setStrategy] = useState<CostSnapshotAllocationStrategy>("ABSORB_ALL_WITH_FLOOR")
  const [amountInput, setAmountInput] = useState("")
  const [reasonCode, setReasonCode] = useState("COST_CORRECTION")
  const [reasonDetail, setReasonDetail] = useState("")
  const [previewResult, setPreviewResult] = useState<CostAdjustmentExecutionResponse | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const localPreview = useMemo(() => {
    const val = Number(amountInput)
    if (!Number.isFinite(val) || kind === "MANUAL_REVALUATION") return null
    const signed = kind === "BLUE_DEDUCTION" ? -Math.abs(val) : Math.abs(val)
    return previewProspectiveAdjustment({
      onHandQty: snapshot.onHandQty,
      totalCostBase: Number(snapshot.totalCostBase),
      movingAvgUnitCost: Number(snapshot.movingAvgUnitCost),
      deltaCostBase: signed,
      strategy,
    })
  }, [amountInput, kind, snapshot, strategy])

  async function submit(dryRun: boolean) {
    const val = Number(amountInput)
    if (!Number.isFinite(val) || val === 0) {
      setError("请输入有效金额/单价")
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      let res: CostAdjustmentExecutionResponse
      if (kind === "MANUAL_REVALUATION") {
        res = await applyManualRevaluation({
          warehouseCode: snapshot.warehouseCode,
          skuCode: snapshot.skuCode,
          targetUnitCost: val,
          reasonCode: reasonCode.trim(),
          reasonDetail: reasonDetail.trim() || "人工重估",
          dryRun,
        })
      } else {
        const signed = kind === "BLUE_DEDUCTION" ? -Math.abs(val) : Math.abs(val)
        res = await applyBlueAdjustment({
          warehouseCode: snapshot.warehouseCode,
          skuCode: snapshot.skuCode,
          adjustmentType: kind,
          deltaCostBase: signed,
          mode,
          allocationStrategy: strategy,
          reasonCode: reasonCode.trim(),
          reasonDetail: reasonDetail.trim() || "成本蓝字调账",
          dryRun,
        })
      }
      if (dryRun) {
        setPreviewResult(res)
        toast.success("试算完成（未写入账本）")
      } else {
        toast.success(`调账已执行：${res.adjustmentCode}`)
        await onApplied()
      }
    } catch (e) {
      setError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>
            成本调账 / 重估 · {snapshot.warehouseCode} / {snapshot.skuCode}
          </DialogTitle>
          <DialogDescription>
            当前在手 {snapshot.onHandQty}，总成本 {formatMoney(snapshot.totalCostBase)}，单价{" "}
            {Number(snapshot.movingAvgUnitCost).toFixed(4)}
          </DialogDescription>
        </DialogHeader>
        <div className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label>调整类型</Label>
              <select
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={kind}
                onChange={(e) => {
                  setKind(
                    e.target.value as "BLUE_DEDUCTION" | "BLUE_SUPPLEMENT" | "MANUAL_REVALUATION",
                  )
                  setPreviewResult(null)
                }}
              >
                <option value="BLUE_DEDUCTION">蓝减（扣减成本）</option>
                <option value="BLUE_SUPPLEMENT">蓝补（补增成本）</option>
                <option value="MANUAL_REVALUATION">人工重估（目标单价）</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label>{kind === "MANUAL_REVALUATION" ? "目标单价 *" : "调整金额(绝对值) *"}</Label>
              <Input
                type="number"
                step="0.01"
                value={amountInput}
                onChange={(e) => setAmountInput(e.target.value)}
              />
            </div>
          </div>

          {kind !== "MANUAL_REVALUATION" && (
            <div className="grid grid-cols-2 gap-3">
              <div className="space-y-1">
                <Label>执行模式</Label>
                <select
                  className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                  value={mode}
                  onChange={(e) => setMode(e.target.value as CostAdjustmentMode)}
                >
                  <option value="PROSPECTIVE_CURRENT">
                    {CostAdjustmentModeLabels.PROSPECTIVE_CURRENT}
                  </option>
                  <option value="RETROACTIVE_REPLAY">
                    {CostAdjustmentModeLabels.RETROACTIVE_REPLAY}
                  </option>
                </select>
              </div>
              <div className="space-y-1">
                <Label>在手分摊策略</Label>
                <select
                  className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                  value={strategy}
                  onChange={(e) => setStrategy(e.target.value as CostSnapshotAllocationStrategy)}
                >
                  <option value="ABSORB_ALL_WITH_FLOOR">全额吸收（零成本保底）</option>
                  <option value="PROPORTIONAL_ON_HAND">按在手比例分摊</option>
                </select>
              </div>
            </div>
          )}

          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label>原因码 *</Label>
              <Input value={reasonCode} onChange={(e) => setReasonCode(e.target.value)} />
            </div>
            <div className="space-y-1">
              <Label>原因说明 *</Label>
              <Input value={reasonDetail} onChange={(e) => setReasonDetail(e.target.value)} />
            </div>
          </div>

          {localPreview && (
            <div className="bg-b2-paper space-y-1 rounded-md border p-3 text-xs">
              <div className="font-medium">本地即时试算</div>
              <div className="flex justify-between font-mono">
                <span>吸收至存货：{formatMoney(localPreview.absorbedCostBase)}</span>
                <span>
                  调整后单价：{localPreview.unitCostAfter.toFixed(4)}（总成本{" "}
                  {formatMoney(localPreview.totalCostAfter)}）
                </span>
              </div>
              {(localPreview.negativeFloorVarianceBase !== 0 ||
                localPreview.zeroStockVarianceBase !== 0) && (
                <div className="text-amber-700 font-mono">
                  差异入账：保底 {formatMoney(localPreview.negativeFloorVarianceBase)} / 零库存{" "}
                  {formatMoney(localPreview.zeroStockVarianceBase)}
                </div>
              )}
            </div>
          )}

          {previewResult && (
            <div className="rounded-md border border-emerald-300 bg-emerald-50/50 p-3 text-xs dark:bg-emerald-950/20">
              <div className="font-medium text-emerald-700">服务端 dryRun 试算结果</div>
              <div className="mt-1 font-mono">
                总成本 {formatMoney(previewResult.before.totalCostBase)} →{" "}
                {formatMoney(previewResult.after.totalCostBase)}；单价{" "}
                {Number(previewResult.before.movingAvgUnitCost).toFixed(4)} →{" "}
                {Number(previewResult.after.movingAvgUnitCost).toFixed(4)}
              </div>
            </div>
          )}

          {error && <p className="text-sm text-destructive">{error}</p>}
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>
            取消
          </Button>
          <Button variant="outline" disabled={submitting} onClick={() => submit(true)}>
            试算（dryRun）
          </Button>
          <Button disabled={submitting} onClick={() => submit(false)}>
            确认执行
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

function LedgersTab({
  warehouseCode,
  skuCode,
  periodKey,
}: {
  warehouseCode: string
  skuCode: string
  periodKey: string
}) {
  const navigate = useNavigate()
  const [exporting, setExporting] = useState(false)
  const { content, pagination, isLoading, error } = useInventoryCostLedgerList({
    warehouseCode: warehouseCode || undefined,
    skuCode: skuCode || undefined,
    periodKey: periodKey || undefined,
  })

  async function handleExport() {
    setExporting(true)
    try {
      const params: Record<string, string> = {}
      if (warehouseCode.trim()) params.warehouseCode = warehouseCode.trim()
      if (skuCode.trim()) params.skuCode = skuCode.trim()
      if (periodKey.trim()) params.periodKey = periodKey.trim()
      const task = await createExportTask("exporter.inventory.cost-ledger", params)
      toast.success(`已创建导出任务 ${task.taskCode}`)
      await navigate({ to: "/tasks" })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setExporting(false)
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex justify-end">
        <PermissionGate permission="inventory:cost:read">
          <Button
            size="sm"
            variant="outline"
            className="rounded-lg"
            disabled={exporting}
            onClick={handleExport}
          >
            {exporting ? "导出中..." : "异步导出成本凭证"}
          </Button>
        </PermissionGate>
      </div>
      <B2Table<InventoryCostLedgerResponse>
        columns={[
          {
            key: "ledgerCode",
            header: "凭证号",
            cell: (l) => <span className="font-mono text-xs">{l.ledgerCode}</span>,
          },
          {
            key: "seq",
            header: "序号",
            className: "text-right",
            cell: (l) => <span className="font-mono text-xs">#{l.ledgerSeq}</span>,
          },
          {
            key: "sku",
            header: "仓库 / SKU",
            cell: (l) => (
              <span className="font-mono text-xs">
                {l.warehouseCode} / {l.skuCode}
              </span>
            ),
          },
          {
            key: "periodKey",
            header: "期间",
            cell: (l) => <span className="font-mono text-xs">{l.periodKey}</span>,
          },
          {
            key: "entryType",
            header: "凭证类型",
            cell: (l) => ENTRY_TYPE_LABELS[l.entryType] ?? l.entryType,
          },
          {
            key: "sourceDocCode",
            header: "来源单号",
            cell: (l) => <span className="font-mono text-xs">{l.sourceDocCode}</span>,
          },
          {
            key: "qtyDelta",
            header: "数量变动",
            className: "text-right",
            cell: (l) => (
              <span className={`font-mono ${l.qtyDelta < 0 ? "text-amber-700" : ""}`}>
                {l.qtyDelta > 0 ? `+${l.qtyDelta}` : l.qtyDelta}
              </span>
            ),
          },
          {
            key: "costDeltaBase",
            header: "成本变动",
            className: "text-right",
            cell: (l) => <span className="font-mono">{formatMoney(l.costDeltaBase)}</span>,
          },
          {
            key: "unitCostApplied",
            header: "应用单价",
            className: "text-right",
            cell: (l) => (
              <span className="font-mono text-xs">{Number(l.unitCostApplied).toFixed(4)}</span>
            ),
          },
          {
            key: "occurredAt",
            header: "发生时间",
            cell: (l) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(l.occurredAt)}
              </span>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(l) => l.ledgerCode}
        emptyText="暂无成本凭证流水"
      />
    </div>
  )
}

function PriceSnapshotsTab({
  warehouseCode,
  skuCode,
  periodKey,
}: {
  warehouseCode: string
  skuCode: string
  periodKey: string
}) {
  const snapshots = useInventoryCostPriceSnapshotList({
    warehouseCode: warehouseCode || undefined,
    skuCode: skuCode || undefined,
  })
  const variances = useInventoryCostVarianceList({
    warehouseCode: warehouseCode || undefined,
    skuCode: skuCode || undefined,
    periodKey: periodKey || undefined,
  })
  const inTransit = useTransferInTransitCostList({
    toWarehouseCode: warehouseCode || undefined,
  })

  const [fromEpoch, setFromEpoch] = useState("1")
  const [toEpoch, setToEpoch] = useState("2")
  const [diff, setDiff] = useState<PriceSnapshotDiffResponse | null>(null)
  const [diffErr, setDiffErr] = useState<string | null>(null)

  async function handleDiff() {
    if (!warehouseCode.trim() || !skuCode.trim()) {
      setDiffErr("请先在右上角输入仓库编码和 SKU 编码")
      return
    }
    setDiffErr(null)
    try {
      const res = await diffPriceSnapshots(
        warehouseCode.trim(),
        skuCode.trim(),
        Number(fromEpoch),
        Number(toEpoch),
      )
      setDiff(res)
    } catch (e) {
      setDiff(null)
      setDiffErr(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center gap-2 rounded-lg border bg-card p-3">
        <span className="text-sm font-medium">Epoch 差异对比</span>
        <Input
          className="h-8 w-20 font-mono text-xs"
          type="number"
          min="1"
          value={fromEpoch}
          onChange={(e) => setFromEpoch(e.target.value)}
          placeholder="起始"
        />
        <span className="text-muted-foreground text-xs">→</span>
        <Input
          className="h-8 w-20 font-mono text-xs"
          type="number"
          min="1"
          value={toEpoch}
          onChange={(e) => setToEpoch(e.target.value)}
          placeholder="目标"
        />
        <Button size="sm" variant="outline" onClick={handleDiff}>
          对比
        </Button>
        {diff && (
          <span className="font-mono text-xs">
            单价：{diff.fromFinalUnitCost ?? "—"} → {diff.toFinalUnitCost ?? "—"}（差{" "}
            {diff.unitCostDiff ?? "—"}） · 总成本差 {diff.totalCostDiff ?? "—"}
          </span>
        )}
        {diffErr && <span className="text-xs text-destructive">{diffErr}</span>}
      </div>

      <SectionTitle note={`${snapshots.total} 条`}>不可变价格快照</SectionTitle>
      <B2Table<InventoryCostPriceSnapshotResponse>
        columns={[
          {
            key: "epoch",
            header: "Epoch / 版本",
            cell: (p) => (
              <span className="font-mono text-xs">
                E{p.projectionEpoch} · v{p.snapshotVersion}
              </span>
            ),
          },
          {
            key: "sku",
            header: "仓库 / SKU",
            cell: (p) => (
              <span className="font-mono text-xs">
                {p.warehouseCode} / {p.skuCode}
              </span>
            ),
          },
          {
            key: "changeType",
            header: "变更类型",
            cell: (p) => p.changeType,
          },
          {
            key: "unitCost",
            header: "单价变动",
            className: "text-right",
            cell: (p) => (
              <span className="font-mono text-xs">
                {Number(p.unitCostBefore).toFixed(4)} → {Number(p.unitCostAfter).toFixed(4)}
              </span>
            ),
          },
          {
            key: "isActive",
            header: "生效",
            cell: (p) => (p.isActive ? "生效中" : `被 E${p.supersededByEpoch} 取代`),
          },
          {
            key: "effectiveAt",
            header: "生效时间",
            cell: (p) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(p.effectiveAt)}
              </span>
            ),
          },
        ]}
        data={snapshots.content ?? []}
        loading={snapshots.isLoading}
        error={snapshots.error as Error | null}
        pagination={snapshots.pagination}
        rowKey={(p) => `${p.projectionEpoch}:${p.snapshotVersion}:${p.ledgerId}`}
        emptyText="暂无价格快照"
      />

      <SectionTitle note={`${variances.total} 条`}>成本差异台账</SectionTitle>
      <B2Table<CostVarianceEntryResponse>
        columns={[
          {
            key: "varianceCode",
            header: "差异单号",
            cell: (v) => <span className="font-mono text-xs">{v.varianceCode}</span>,
          },
          {
            key: "varianceType",
            header: "差异类型",
            cell: (v) => v.varianceType,
          },
          {
            key: "periodKey",
            header: "期间",
            cell: (v) => <span className="font-mono text-xs">{v.periodKey}</span>,
          },
          {
            key: "amountBase",
            header: "差异金额",
            className: "text-right",
            cell: (v) => <span className="font-mono">{formatMoney(v.amountBase)}</span>,
          },
          {
            key: "sourceDocCode",
            header: "来源单号",
            cell: (v) => <span className="font-mono text-xs">{v.sourceDocCode}</span>,
          },
        ]}
        data={variances.content ?? []}
        loading={variances.isLoading}
        error={variances.error as Error | null}
        pagination={variances.pagination}
        rowKey={(v) => v.varianceCode}
        emptyText="暂无成本差异"
      />

      <SectionTitle note={`${inTransit.total} 条`}>调拨在途成本</SectionTitle>
      <B2Table<TransferInTransitCostResponse>
        columns={[
          {
            key: "shipmentCode",
            header: "发运单",
            cell: (t) => <span className="font-mono text-xs">{t.shipmentCode}</span>,
          },
          {
            key: "route",
            header: "调拨路径",
            cell: (t) => (
              <span className="font-mono text-xs">
                {t.fromWarehouseCode} → {t.toWarehouseCode}
              </span>
            ),
          },
          {
            key: "skuCode",
            header: "SKU / 数量",
            cell: (t) => (
              <span className="font-mono text-xs">
                {t.skuCode} × {t.quantity}
              </span>
            ),
          },
          {
            key: "goodsCostBase",
            header: "商品成本",
            className: "text-right",
            cell: (t) => <span className="font-mono">{formatMoney(t.goodsCostBase)}</span>,
          },
          {
            key: "allocatedFreightBase",
            header: "资本化头程",
            className: "text-right",
            cell: (t) => <span className="font-mono">{formatMoney(t.allocatedFreightBase)}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (t) => <B2Badge status={t.status} labels={TRANSIT_STATUS_LABELS} />,
          },
          auditTimeColumn(),
        ]}
        data={inTransit.content ?? []}
        loading={inTransit.isLoading}
        error={inTransit.error as Error | null}
        pagination={inTransit.pagination}
        rowKey={(t) => `${t.shipmentCode}:${t.skuCode}`}
        emptyText="暂无调拨在途成本"
      />
    </div>
  )
}

function AuditsTab({ warehouseCode, skuCode }: { warehouseCode: string; skuCode: string }) {
  const queryClient = useQueryClient()
  const audits = useInventoryCostAuditList({
    warehouseCode: warehouseCode || undefined,
    skuCode: skuCode || undefined,
  })
  const periods = useCostAccountingPeriods()
  const [chainResult, setChainResult] = useState<AuditChainVerificationResponse | null>(null)
  const [verifying, setVerifying] = useState(false)
  const [closingKey, setClosingKey] = useState<string | null>(null)

  async function handleVerify() {
    if (!warehouseCode.trim() || !skuCode.trim()) {
      toast.error("请先在右上角输入仓库编码和 SKU 编码")
      return
    }
    setVerifying(true)
    try {
      const res = await verifyInventoryCostAuditChain(warehouseCode.trim(), skuCode.trim())
      setChainResult(res)
      if (res.valid) toast.success(`哈希链完整有效（共 ${res.recordCount} 条）`)
      else toast.error(`哈希链异常：断裂于 ${res.brokenAtAuditCode}`)
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setVerifying(false)
    }
  }

  async function handleClosePeriod(periodKey: string) {
    setClosingKey(periodKey)
    try {
      await closeCostAccountingPeriod(periodKey)
      toast.success(`会计期间 ${periodKey} 已关账`)
      await queryClient.invalidateQueries({ queryKey: ["inventory-cost", "periods"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setClosingKey(null)
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border bg-card p-3">
        <div className="text-sm">
          SHA-256 不可篡改审计链校验
          {chainResult && (
            <span
              className={`ml-3 font-mono text-xs ${chainResult.valid ? "text-emerald-600" : "text-destructive"}`}
            >
              {chainResult.valid
                ? `校验通过（${chainResult.recordCount} 条）`
                : `校验失败：${chainResult.brokenAtAuditCode}`}
            </span>
          )}
        </div>
        <Button size="sm" variant="outline" disabled={verifying} onClick={handleVerify}>
          {verifying ? "校验中..." : "校验哈希链"}
        </Button>
      </div>

      <SectionTitle note={`${(periods.data ?? []).length} 个期间`}>会计期间关账</SectionTitle>
      <B2Table<CostAccountingPeriodResponse>
        columns={[
          {
            key: "periodKey",
            header: "会计期间",
            cell: (p) => <span className="font-mono font-medium">{p.periodKey}</span>,
          },
          {
            key: "range",
            header: "起止日期",
            cell: (p) => (
              <span className="font-mono text-xs">
                {formatDate(p.periodStart)} ~ {formatDate(p.periodEnd)}
              </span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (p) => <B2Badge status={p.status} labels={PERIOD_STATUS_LABELS} />,
          },
          {
            key: "snapshotCount",
            header: "快照数",
            className: "text-right",
            cell: (p) => <span className="font-mono">{p.snapshotCount}</span>,
          },
          {
            key: "totalInventoryValueBase",
            header: "期末存货货值",
            className: "text-right",
            cell: (p) => (
              <span className="font-mono">{formatMoney(p.totalInventoryValueBase)}</span>
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "操作",
            className: "text-right",
            cell: (p) =>
              p.status === "OPEN" ? (
                <PermissionGate permission="inventory:cost:period:close">
                  <ConfirmActionButton
                    label="关账"
                    pending={closingKey === p.periodKey}
                    disabled={closingKey !== null}
                    confirmTitle={`确认关闭会计期间 ${p.periodKey}？`}
                    confirmDescription="关账将校验顺序性并冻结该期间历史成本快照，关账后不可逆。"
                    onConfirm={() => handleClosePeriod(p.periodKey)}
                  />
                </PermissionGate>
              ) : (
                <span className="text-muted-foreground text-xs">{formatDateTime(p.closedAt)}</span>
              ),
          },
        ]}
        data={periods.data ?? []}
        loading={periods.isLoading}
        error={periods.error as Error | null}
        rowKey={(p) => p.periodKey}
        emptyText="暂无会计期间记录"
      />

      <SectionTitle note={`${audits.total} 条`}>成本审计日志</SectionTitle>
      <B2Table<InventoryCostAuditLogResponse>
        columns={[
          {
            key: "auditCode",
            header: "审计号",
            cell: (a) => <span className="font-mono text-xs">{a.auditCode}</span>,
          },
          {
            key: "actionType",
            header: "动作",
            cell: (a) => a.actionType,
          },
          {
            key: "sku",
            header: "仓库 / SKU",
            cell: (a) => (
              <span className="font-mono text-xs">
                {a.warehouseCode} / {a.skuCode}
              </span>
            ),
          },
          {
            key: "deltaCostBase",
            header: "成本变动",
            className: "text-right",
            cell: (a) => <span className="font-mono">{formatMoney(a.deltaCostBase)}</span>,
          },
          {
            key: "traceId",
            header: "TraceId",
            cell: (a) => (
              <span className="font-mono text-xs text-muted-foreground">{a.traceId || "—"}</span>
            ),
          },
          {
            key: "recordHash",
            header: "记录哈希",
            cell: (a) => (
              <span className="font-mono text-xs text-muted-foreground">
                {a.recordHash.slice(0, 12)}…
              </span>
            ),
          },
          {
            key: "createdAt",
            header: "时间",
            cell: (a) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(a.createdAt)}
              </span>
            ),
          },
        ]}
        data={audits.content ?? []}
        loading={audits.isLoading}
        error={audits.error as Error | null}
        pagination={audits.pagination}
        rowKey={(a) => a.auditCode}
        emptyText="暂无审计日志"
      />
    </div>
  )
}
