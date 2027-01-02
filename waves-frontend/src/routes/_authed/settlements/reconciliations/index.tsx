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
  cancelReconciliationStatement,
  confirmReconciliationStatement,
  createReconciliationStatement,
  exportReconciliationStatement,
  recordReconciliationFeedback,
  resolveReconciliationDiscrepancy,
  sendReconciliationStatement,
} from "@/lib/api/settlement"
import { useReconciliationStatementList } from "@/lib/queries/use-settlement"
import {
  type DiscrepancyResolution,
  DiscrepancyResolutionLabels,
  type DiscrepancyType,
  DiscrepancyTypeLabels,
  type ReconciliationDiscrepancyResponse,
  type ReconciliationStatementResponse,
  ReconciliationStatusLabels,
} from "@/lib/schemas/settlement"
import { formatDate, formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/settlements/reconciliations/")({
  component: ReconciliationsPage,
})

const STATUS_FILTERS: { label: string; status?: string }[] = [
  { label: "全部" },
  { label: "草稿", status: "DRAFT" },
  { label: "已发出", status: "SENT" },
  { label: "有差异", status: "DISPUTED" },
  { label: "已确认", status: "CONFIRMED" },
  { label: "已作废", status: "CANCELLED" },
]

function ReconciliationsPage() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [statusIdx, setStatusIdx] = useState(0)
  const [selectedCode, setSelectedCode] = useState<string | null>(null)
  const [createOpen, setCreateOpen] = useState(false)
  const [feedbackTarget, setFeedbackTarget] = useState<ReconciliationStatementResponse | null>(null)
  const [pendingKey, setPendingKey] = useState<string | null>(null)

  const status = STATUS_FILTERS[statusIdx]?.status
  const { content, pagination, setPage, isLoading, error } = useReconciliationStatementList({
    status,
  })
  const rows = content ?? []
  const selected = rows.find((r) => r.statementCode === selectedCode) ?? rows[0] ?? null

  async function refresh() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["reconciliation-statement"] }),
      queryClient.invalidateQueries({ queryKey: ["settlement-order"] }),
    ])
  }

  async function runAction(key: string, label: string, fn: () => Promise<unknown>) {
    setPendingKey(key)
    try {
      await fn()
      toast.success(`已${label}`)
      await refresh()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPendingKey(null)
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="对账单管理"
        actions={
          <PermissionGate permission="settlement:reconciliation:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              从结算单生成对账单
            </Button>
          </PermissionGate>
        }
      />

      <FilterChips
        items={STATUS_FILTERS.map((f) => f.label)}
        active={statusIdx}
        onChange={(i) => {
          setStatusIdx(i)
          setPage(0)
        }}
      />

      <B2Table<ReconciliationStatementResponse>
        columns={[
          {
            key: "statementCode",
            header: "对账单号",
            cell: (r) => <span className="font-mono text-xs">{r.statementCode}</span>,
          },
          {
            key: "settlementOrderCode",
            header: "结算单号",
            cell: (r) => <span className="font-mono text-xs">{r.settlementOrderCode}</span>,
          },
          {
            key: "counterpartyName",
            header: "对手方",
            cell: (r) => r.counterpartyName || r.counterpartyCode,
          },
          {
            key: "period",
            header: "账期",
            cell: (r) => (
              <span className="font-mono text-xs">
                {formatDate(r.periodStart)} ~ {formatDate(r.periodEnd)}
              </span>
            ),
          },
          {
            key: "systemAmount",
            header: "系统金额",
            className: "text-right",
            cell: (r) => (
              <span className="font-mono">
                {r.currencyCode} {formatMoney(r.systemAmount)}
              </span>
            ),
          },
          {
            key: "discrepancyAmount",
            header: "差异金额",
            className: "text-right",
            cell: (r) => (
              <span
                className={`font-mono ${Number(r.discrepancyAmount) !== 0 ? "text-amber-700 font-medium" : "text-muted-foreground"}`}
              >
                {formatMoney(r.discrepancyAmount)}
              </span>
            ),
          },
          {
            key: "status",
            header: "状态",
            cell: (r) => <B2Badge status={r.status} labels={ReconciliationStatusLabels} />,
          },
          auditTimeColumn(),
        ]}
        data={rows}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(r) => r.statementCode}
        onRowClick={(r) => setSelectedCode(r.statementCode)}
        emptyText="暂无对账单"
      />

      {selected && (
        <div className="space-y-4 rounded-lg border bg-card p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <div className="flex items-center gap-2">
                <span className="font-mono font-semibold">{selected.statementCode}</span>
                <B2Badge status={selected.status} labels={ReconciliationStatusLabels} />
              </div>
              <div className="text-muted-foreground mt-0.5 text-xs">
                关联结算单 {selected.settlementOrderCode} · 创建时间{" "}
                {formatDateTime(selected.createdAt)} · 修改时间 {formatDateTime(selected.updatedAt)}{" "}
                · 发出时间 {formatDateTime(selected.sentAt) || "—"} · 确认时间{" "}
                {formatDateTime(selected.confirmedAt) || "—"}
              </div>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <PermissionGate permission="task:export:create">
                <Button
                  size="sm"
                  variant="outline"
                  className="rounded-lg"
                  disabled={pendingKey !== null}
                  onClick={async () => {
                    setPendingKey("export")
                    try {
                      const task = await exportReconciliationStatement(selected.statementCode)
                      toast.success(
                        `对账单导出任务已创建：${task.taskCode}，完成后可在任务中心下载`,
                        {
                          action: {
                            label: "前往任务中心",
                            onClick: () => void navigate({ to: "/tasks" }),
                          },
                        },
                      )
                      await queryClient.invalidateQueries({ queryKey: ["task"] })
                    } catch (e) {
                      toast.error(
                        e instanceof ApiError || e instanceof Error ? e.message : String(e),
                      )
                    } finally {
                      setPendingKey(null)
                    }
                  }}
                >
                  导出 3-Sheet Excel
                </Button>
              </PermissionGate>
              <PermissionGate permission="settlement:reconciliation:write">
                {selected.status === "DRAFT" && (
                  <ActionButton
                    label="发出对账单"
                    pending={pendingKey === "send"}
                    disabled={pendingKey !== null}
                    onClick={() =>
                      runAction("send", "发出对账单", () =>
                        sendReconciliationStatement(selected.statementCode),
                      )
                    }
                  />
                )}
                {(selected.status === "SENT" || selected.status === "DISPUTED") && (
                  <Button
                    size="sm"
                    variant="outline"
                    className="rounded-lg"
                    onClick={() => setFeedbackTarget(selected)}
                  >
                    录入对手方反馈
                  </Button>
                )}
                {(selected.status === "SENT" || selected.status === "DISPUTED") && (
                  <ActionButton
                    label="确认对账"
                    pending={pendingKey === "confirm"}
                    disabled={pendingKey !== null}
                    onClick={() =>
                      runAction("confirm", "确认对账（联动结算单推进）", () =>
                        confirmReconciliationStatement(selected.statementCode),
                      )
                    }
                  />
                )}
                {selected.status !== "CONFIRMED" && selected.status !== "CANCELLED" && (
                  <ConfirmActionButton
                    label="作废"
                    pending={pendingKey === "cancel"}
                    disabled={pendingKey !== null}
                    confirmTitle={`确认作废对账单 ${selected.statementCode}？`}
                    confirmDescription="作废后不可再发出或确认。"
                    onConfirm={() =>
                      runAction("cancel", "作废对账单", () =>
                        cancelReconciliationStatement(selected.statementCode),
                      )
                    }
                  />
                )}
              </PermissionGate>
            </div>
          </div>

          <SectionTitle note={`${selected.discrepancies.length} 项`}>差异明细与核销</SectionTitle>
          <B2Table<ReconciliationDiscrepancyResponse>
            columns={[
              {
                key: "discrepancyCode",
                header: "差异号",
                cell: (d) => <span className="font-mono text-xs">{d.discrepancyCode}</span>,
              },
              {
                key: "discrepancyType",
                header: "类型",
                cell: (d) => DiscrepancyTypeLabels[d.discrepancyType] ?? d.discrepancyType,
              },
              {
                key: "amounts",
                header: "系统 / 对手方 / 差异",
                className: "text-right",
                cell: (d) => (
                  <span className="font-mono text-xs">
                    {formatMoney(d.systemAmount)} / {formatMoney(d.counterpartyAmount)} /{" "}
                    <strong className="text-amber-700">{formatMoney(d.diffAmount)}</strong>
                  </span>
                ),
              },
              {
                key: "resolution",
                header: "处理结论",
                cell: (d) =>
                  d.resolution
                    ? `${DiscrepancyResolutionLabels[d.resolution] ?? d.resolution}${d.generatedItemCode ? ` (${d.generatedItemCode})` : ""}`
                    : "待处理",
              },
              {
                key: "actions",
                header: "核销操作",
                className: "text-right",
                cell: (d) =>
                  !d.resolution && selected.status === "DISPUTED" ? (
                    <PermissionGate permission="settlement:reconciliation:write">
                      <div className="flex justify-end gap-1">
                        {(
                          [
                            "ADJUST_SETTLEMENT",
                            "DEFER_NEXT_PERIOD",
                            "REJECTED",
                          ] as DiscrepancyResolution[]
                        ).map((res) => (
                          <Button
                            key={res}
                            size="sm"
                            variant="outline"
                            disabled={pendingKey !== null}
                            onClick={() =>
                              runAction(`res-${d.discrepancyCode}-${res}`, "处理差异", () =>
                                resolveReconciliationDiscrepancy(
                                  selected.statementCode,
                                  d.discrepancyCode,
                                  { resolution: res, resolutionNote: `前端核销：${res}` },
                                ),
                              )
                            }
                          >
                            {DiscrepancyResolutionLabels[res]}
                          </Button>
                        ))}
                      </div>
                    </PermissionGate>
                  ) : null,
              },
            ]}
            data={selected.discrepancies}
            rowKey={(d) => d.discrepancyCode}
            emptyText="无差异明细"
          />
        </div>
      )}

      <CreateStatementDialog
        open={createOpen}
        onOpenChange={setCreateOpen}
        onCreated={async (code) => {
          setSelectedCode(code)
          await refresh()
        }}
      />
      {feedbackTarget && (
        <FeedbackDialog
          statement={feedbackTarget}
          onClose={() => setFeedbackTarget(null)}
          onSaved={async () => {
            await refresh()
            setFeedbackTarget(null)
          }}
        />
      )}
    </div>
  )
}

function CreateStatementDialog({
  open,
  onOpenChange,
  onCreated,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  onCreated: (code: string) => Promise<void>
}) {
  const [settlementOrderCode, setSettlementOrderCode] = useState("")
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      const created = await createReconciliationStatement({
        settlementOrderCode: settlementOrderCode.trim(),
        remark: remark.trim() || null,
      })
      toast.success(`对账单 ${created.statementCode} 已生成`)
      await onCreated(created.statementCode)
      onOpenChange(false)
      setSettlementOrderCode("")
      setRemark("")
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>从结算单生成对账单</DialogTitle>
          <DialogDescription>仅支持处于 CONFIRMED 状态的结算单生成对账单。</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="rec-so">结算单号 *</Label>
            <Input
              id="rec-so"
              value={settlementOrderCode}
              onChange={(e) => setSettlementOrderCode(e.target.value)}
              placeholder="如 SET-20261219-001"
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="rec-remark">备注</Label>
            <Input id="rec-remark" value={remark} onChange={(e) => setRemark(e.target.value)} />
          </div>
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "生成中..." : "生成"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function FeedbackDialog({
  statement,
  onClose,
  onSaved,
}: {
  statement: ReconciliationStatementResponse
  onClose: () => void
  onSaved: () => Promise<void>
}) {
  const [counterpartyAmount, setCounterpartyAmount] = useState(String(statement.systemAmount))
  const [addDisc, setAddDisc] = useState(false)
  const [discType, setDiscType] = useState<DiscrepancyType>("PRICE_DIFF")
  const [sourceCode, setSourceCode] = useState("")
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const cpAmt = Number(counterpartyAmount)
    if (!Number.isFinite(cpAmt)) {
      setError("对手方金额无效")
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await recordReconciliationFeedback(statement.statementCode, {
        counterpartyAmount: cpAmt,
        remark: remark.trim() || null,
        discrepancies:
          addDisc || Math.abs(cpAmt - Number(statement.systemAmount)) > 0.0001
            ? [
                {
                  sourceCode: sourceCode.trim() || null,
                  discrepancyType: discType,
                  systemAmount: Number(statement.systemAmount),
                  counterpartyAmount: cpAmt,
                },
              ]
            : [],
      })
      toast.success("已录入对手方反馈")
      await onSaved()
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>录入对手方反馈 · {statement.statementCode}</DialogTitle>
          <DialogDescription>
            系统金额：{statement.currencyCode} {formatMoney(statement.systemAmount)}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="fb-amt">对手方确认金额 *</Label>
            <Input
              id="fb-amt"
              type="number"
              step="0.01"
              value={counterpartyAmount}
              onChange={(e) => setCounterpartyAmount(e.target.value)}
              required
            />
          </div>
          <label className="flex items-center gap-1.5 text-sm">
            <input
              type="checkbox"
              checked={addDisc}
              onChange={(e) => setAddDisc(e.target.checked)}
            />
            附带差异明细（金额不一致时自动登记）
          </label>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label>差异类型</Label>
              <select
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={discType}
                onChange={(e) => setDiscType(e.target.value as DiscrepancyType)}
              >
                {Object.entries(DiscrepancyTypeLabels).map(([k, v]) => (
                  <option key={k} value={k}>
                    {v}
                  </option>
                ))}
              </select>
            </div>
            <div className="space-y-1">
              <Label>来源单号</Label>
              <Input value={sourceCode} onChange={(e) => setSourceCode(e.target.value)} />
            </div>
          </div>
          <div className="space-y-1">
            <Label>备注</Label>
            <Input value={remark} onChange={(e) => setRemark(e.target.value)} />
          </div>
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "提交中..." : "提交反馈"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
