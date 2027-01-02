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
  B2Badge,
  B2PageHeader,
  B2Table,
  FilterChips,
  SectionTitle,
  auditTimeColumn,
} from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import { createCreditTerm, updateCreditTerm } from "@/lib/api/settlement"
import { createExportTask } from "@/lib/api/task"
import {
  useCreditTermList,
  useSettlementAging,
  useSettlementAgingRows,
} from "@/lib/queries/use-settlement"
import {
  CounterpartyTypeLabels,
  type CounterpartyTypeSchema,
  SettlementDirectionLabels,
} from "@/lib/schemas/common"
import type { z } from "zod"

type CounterpartyType = z.infer<typeof CounterpartyTypeSchema>
import {
  AgingBucketLabels,
  type AgingRowResponse,
  type CounterpartyCreditTermResponse,
  type CreditTermType,
  CreditTermTypeLabels,
} from "@/lib/schemas/settlement"
import { formatDate, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/settlements/credit-terms/")({
  component: CreditTermsAndAgingPage,
})

const DIR_FILTERS: { label: string; direction?: string }[] = [
  { label: "全部往来" },
  { label: "应付 AP", direction: "PAYABLE" },
  { label: "应收 AR", direction: "RECEIVABLE" },
]

function CreditTermsAndAgingPage() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [dirIdx, setDirIdx] = useState(0)
  const [asOfDate, setAsOfDate] = useState("")
  const [exporting, setExporting] = useState(false)
  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<CounterpartyCreditTermResponse | null>(null)

  const direction = DIR_FILTERS[dirIdx]?.direction
  const aging = useSettlementAging({
    asOfDate: asOfDate || undefined,
    direction,
  })
  const agingRows = useSettlementAgingRows({
    asOfDate: asOfDate || undefined,
    direction,
  })
  const terms = useCreditTermList()

  async function handleExportAging() {
    setExporting(true)
    try {
      const params: Record<string, string> = {}
      if (direction) params.direction = direction
      if (asOfDate) params.asOfDate = asOfDate
      const task = await createExportTask("exporter.settlement.aging", params)
      toast.success(`已创建导出任务 ${task.taskCode}`)
      await navigate({ to: "/tasks" })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setExporting(false)
    }
  }

  const buckets = aging.data?.buckets ?? []
  const bucketEmoji: Record<string, string> = {
    NOT_DUE: "🟢",
    OVERDUE_1_30: "🟡",
    OVERDUE_31_60: "🟠",
    OVERDUE_61_90: "🔴",
    OVERDUE_90_PLUS: "⛔",
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="账期与账龄分析"
        actions={
          <div className="flex items-center gap-2">
            <PermissionGate permission="settlement:report:export">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                disabled={exporting}
                onClick={handleExportAging}
              >
                {exporting ? "导出中..." : "异步导出账龄"}
              </Button>
            </PermissionGate>
            <PermissionGate permission="settlement:credit_term:write">
              <Button
                size="sm"
                className="rounded-lg"
                onClick={() => {
                  setEditTarget(null)
                  setDialogOpen(true)
                }}
              >
                新增账期规则
              </Button>
            </PermissionGate>
          </div>
        }
      />

      {/* 账龄筛选 */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <FilterChips items={DIR_FILTERS.map((d) => d.label)} active={dirIdx} onChange={setDirIdx} />
        <div className="flex items-center gap-2">
          <span className="text-muted-foreground text-xs">基准日</span>
          <Input
            type="date"
            className="h-9 w-40"
            value={asOfDate}
            onChange={(e) => setAsOfDate(e.target.value)}
          />
        </div>
      </div>

      {/* 5 档账龄 KPI */}
      <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
        {buckets.map((b) => (
          <div key={b.bucket} className="bg-card rounded-xl border p-4">
            <div className="flex items-center justify-between text-xs text-muted-foreground">
              <span>{AgingBucketLabels[b.bucket] ?? b.bucket}</span>
              <span>{bucketEmoji[b.bucket] ?? "📊"}</span>
            </div>
            <div className="mt-2 font-mono text-lg font-semibold">
              {aging.isLoading ? "…" : formatMoney(b.unpaidAmountBase)}
            </div>
            <div className="text-muted-foreground mt-0.5 text-xs">{b.count} 笔未结</div>
          </div>
        ))}
      </div>

      <SectionTitle note={`${agingRows.total} 笔未结清`}>账龄明细</SectionTitle>
      <B2Table<AgingRowResponse>
        columns={[
          {
            key: "settlementOrderCode",
            header: "结算单号",
            cell: (r) => <span className="font-mono text-xs">{r.settlementOrderCode}</span>,
          },
          {
            key: "direction",
            header: "方向",
            cell: (r) => <B2Badge status={r.direction} labels={SettlementDirectionLabels} />,
          },
          {
            key: "counterpartyName",
            header: "对手方",
            cell: (r) => r.counterpartyName || r.counterpartyCode,
          },
          {
            key: "dueDate",
            header: "到期日",
            cell: (r) => <span className="font-mono text-xs">{formatDate(r.dueDate)}</span>,
          },
          {
            key: "overdueDays",
            header: "逾期天数",
            className: "text-right",
            cell: (r) => (
              <span
                className={`font-mono ${r.overdueDays > 0 ? "text-destructive font-medium" : ""}`}
              >
                {r.overdueDays}
              </span>
            ),
          },
          {
            key: "bucket",
            header: "账龄区间",
            cell: (r) => AgingBucketLabels[r.bucket] ?? r.bucket,
          },
          {
            key: "unpaidAmountBase",
            header: "未结本位币",
            className: "text-right",
            cell: (r) => <span className="font-mono">{formatMoney(r.unpaidAmountBase)}</span>,
          },
        ]}
        data={agingRows.content ?? []}
        loading={agingRows.isLoading}
        error={agingRows.error as Error | null}
        pagination={agingRows.pagination}
        rowKey={(r) => r.settlementOrderCode}
        emptyText="暂无未结清账龄明细"
      />

      <SectionTitle note={`${terms.total} 条`}>对手方账期配置</SectionTitle>
      <B2Table<CounterpartyCreditTermResponse>
        columns={[
          {
            key: "termCode",
            header: "规则编码",
            cell: (t) => <span className="font-mono text-xs">{t.termCode}</span>,
          },
          {
            key: "counterparty",
            header: "对手方",
            cell: (t) => (
              <span className="text-xs">
                {CounterpartyTypeLabels[t.counterpartyType]} ·{" "}
                <span className="font-mono">{t.counterpartyCode}</span>
              </span>
            ),
          },
          {
            key: "termType",
            header: "账期类型",
            cell: (t) => CreditTermTypeLabels[t.termType] ?? t.termType,
          },
          {
            key: "rule",
            header: "参数",
            cell: (t) => (
              <span className="font-mono text-xs">
                {t.termType === "NET_DAYS"
                  ? `Net ${t.netDays} 天`
                  : t.termType === "MONTHLY_CLOSE"
                    ? `截账 ${t.cutoffDay} 日 / 付款 ${t.paymentDay} 日`
                    : "预付"}
              </span>
            ),
          },
          {
            key: "defaultCurrency",
            header: "默认币种",
            cell: (t) => <span className="font-mono text-xs">{t.defaultCurrency}</span>,
          },
          {
            key: "creditLimitBase",
            header: "信用额度",
            className: "text-right",
            cell: (t) => (
              <span className="font-mono text-xs">
                {t.creditLimitBase != null ? formatMoney(t.creditLimitBase) : "—"}
              </span>
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "操作",
            className: "text-right",
            cell: (t) => (
              <PermissionGate permission="settlement:credit_term:write">
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => {
                    setEditTarget(t)
                    setDialogOpen(true)
                  }}
                >
                  编辑
                </Button>
              </PermissionGate>
            ),
          },
        ]}
        data={terms.content ?? []}
        loading={terms.isLoading}
        error={terms.error as Error | null}
        pagination={terms.pagination}
        rowKey={(t) => t.termCode}
        emptyText="暂无账期规则"
      />

      <CreditTermDialog
        open={dialogOpen}
        onOpenChange={setDialogOpen}
        initial={editTarget}
        onSaved={() => {
          void queryClient.invalidateQueries({ queryKey: ["credit-term"] })
          void queryClient.invalidateQueries({ queryKey: ["settlement-aging"] })
        }}
      />
    </div>
  )
}

function CreditTermDialog({
  open,
  onOpenChange,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  initial: CounterpartyCreditTermResponse | null
  onSaved: () => void
}) {
  const isEdit = initial !== null
  const [termCode, setTermCode] = useState("")
  const [counterpartyType, setCounterpartyType] = useState<CounterpartyType>("SUPPLIER")
  const [counterpartyCode, setCounterpartyCode] = useState("")
  const [termType, setTermType] = useState<CreditTermType>("NET_DAYS")
  const [netDays, setNetDays] = useState("30")
  const [cutoffDay, setCutoffDay] = useState("25")
  const [paymentDay, setPaymentDay] = useState("15")
  const [defaultCurrency, setDefaultCurrency] = useState("CNY")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setTermCode(initial.termCode)
      setCounterpartyType(initial.counterpartyType)
      setCounterpartyCode(initial.counterpartyCode)
      setTermType(initial.termType)
      setNetDays(String(initial.netDays))
      setCutoffDay(String(initial.cutoffDay ?? 25))
      setPaymentDay(String(initial.paymentDay ?? 15))
      setDefaultCurrency(initial.defaultCurrency)
    } else {
      setTermCode(`CT-${Date.now().toString().slice(-6)}`)
      setCounterpartyType("SUPPLIER")
      setCounterpartyCode("")
      setTermType("NET_DAYS")
      setNetDays("30")
      setCutoffDay("25")
      setPaymentDay("15")
      setDefaultCurrency("CNY")
    }
  }, [open, initial])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      const payload = {
        termType,
        netDays: termType === "NET_DAYS" ? Number(netDays) : 0,
        cutoffDay: termType === "MONTHLY_CLOSE" ? Number(cutoffDay) : null,
        paymentDay: termType === "MONTHLY_CLOSE" ? Number(paymentDay) : null,
        defaultCurrency: defaultCurrency.trim().toUpperCase() || "CNY",
        status: 1,
      }
      if (isEdit && initial) {
        await updateCreditTerm(initial.termCode, payload)
        toast.success("账期规则已更新")
      } else {
        await createCreditTerm({
          termCode: termCode.trim(),
          counterpartyType,
          counterpartyCode: counterpartyCode.trim(),
          ...payload,
        })
        toast.success("账期规则已创建")
      }
      onSaved()
      onOpenChange(false)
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
          <DialogTitle>{isEdit ? "编辑账期规则" : "新增账期规则"}</DialogTitle>
          <DialogDescription>新建结算单确认时将按此规则自动推算到期日。</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="ct-code">规则编码 *</Label>
            <Input
              id="ct-code"
              value={termCode}
              onChange={(e) => setTermCode(e.target.value)}
              disabled={isEdit}
              required
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label>对手方类型</Label>
              <select
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={counterpartyType}
                onChange={(e) => setCounterpartyType(e.target.value as CounterpartyType)}
                disabled={isEdit}
              >
                <option value="SUPPLIER">供应商</option>
                <option value="LOGISTICS">物流商</option>
                <option value="CUSTOMER">客户</option>
                <option value="PLATFORM">平台</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="ct-cp">对手方编码 *</Label>
              <Input
                id="ct-cp"
                value={counterpartyCode}
                onChange={(e) => setCounterpartyCode(e.target.value)}
                disabled={isEdit}
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label>账期类型</Label>
              <select
                className="h-9 w-full rounded-md border bg-background px-2 text-sm"
                value={termType}
                onChange={(e) => setTermType(e.target.value as CreditTermType)}
              >
                <option value="PREPAID">预付/现结</option>
                <option value="NET_DAYS">出账后 N 天</option>
                <option value="MONTHLY_CLOSE">月结固定日</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label>默认币种</Label>
              <Input
                className="font-mono uppercase"
                value={defaultCurrency}
                onChange={(e) => setDefaultCurrency(e.target.value)}
              />
            </div>
          </div>
          {termType === "NET_DAYS" && (
            <div className="space-y-1">
              <Label>账期天数 (Net Days)</Label>
              <Input
                type="number"
                min="0"
                value={netDays}
                onChange={(e) => setNetDays(e.target.value)}
              />
            </div>
          )}
          {termType === "MONTHLY_CLOSE" && (
            <div className="grid grid-cols-2 gap-3">
              <div className="space-y-1">
                <Label>截账日 (1-28)</Label>
                <Input
                  type="number"
                  min="1"
                  max="28"
                  value={cutoffDay}
                  onChange={(e) => setCutoffDay(e.target.value)}
                />
              </div>
              <div className="space-y-1">
                <Label>付款日 (1-28)</Label>
                <Input
                  type="number"
                  min="1"
                  max="28"
                  value={paymentDay}
                  onChange={(e) => setPaymentDay(e.target.value)}
                />
              </div>
            </div>
          )}
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
