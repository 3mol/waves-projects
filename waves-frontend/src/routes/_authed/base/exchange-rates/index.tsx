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
import { B2Badge, B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { createExchangeRate, resolveExchangeRate, updateExchangeRate } from "@/lib/api/base"
import { ApiError } from "@/lib/api/client"
import { useExchangeRateList } from "@/lib/queries/use-base"
import {
  type ExchangeRateResponse,
  ExchangeRateSourceLabels,
  type ResolvedExchangeRateResponse,
} from "@/lib/schemas/base"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/base/exchange-rates/")({
  component: ExchangeRatesPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function todayIso(): string {
  const now = new Date()
  const p = (n: number) => String(n).padStart(2, "0")
  return `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())}`
}

function ExchangeRatesPage() {
  const queryClient = useQueryClient()
  const [fromFilter, setFromFilter] = useState("")
  const [toFilter, setToFilter] = useState("")
  const [statusFilter, setStatusFilter] = useState<string>("")

  const { content, pagination, setPage, isLoading, error } = useExchangeRateList({
    fromCurrency: fromFilter || undefined,
    toCurrency: toFilter || undefined,
    status: statusFilter === "" ? undefined : Number(statusFilter),
  })

  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<ExchangeRateResponse | null>(null)

  // Live FX resolver state
  const [resolveFrom, setResolveFrom] = useState("USD")
  const [resolveTo, setResolveTo] = useState("CNY")
  const [resolveDate, setResolveDate] = useState(todayIso())
  const [resolving, setResolving] = useState(false)
  const [resolved, setResolved] = useState<ResolvedExchangeRateResponse | null>(null)
  const [resolveError, setResolveError] = useState<string | null>(null)

  async function handleResolve() {
    setResolving(true)
    setResolveError(null)
    try {
      const res = await resolveExchangeRate(
        resolveFrom.trim().toUpperCase(),
        resolveTo.trim().toUpperCase(),
        resolveDate || undefined,
      )
      setResolved(res)
    } catch (e) {
      setResolved(null)
      setResolveError(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setResolving(false)
    }
  }

  function refresh() {
    void queryClient.invalidateQueries({ queryKey: ["base-exchange-rates"] })
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="汇率管理"
        actions={
          <PermissionGate permission="base:exchange_rate:write">
            <Button
              size="sm"
              className="rounded-lg"
              onClick={() => {
                setEditTarget(null)
                setDialogOpen(true)
              }}
            >
              新增汇率
            </Button>
          </PermissionGate>
        }
      />

      {/* 实时汇率试算器 */}
      <div className="space-y-3 rounded-lg border bg-card p-4">
        <div className="text-sm font-medium">实时汇率查询（支持自动反向折算）</div>
        <div className="flex flex-wrap items-end gap-3">
          <div className="space-y-1">
            <Label htmlFor="fx-from" className="text-xs text-muted-foreground">
              源币种
            </Label>
            <Input
              id="fx-from"
              className="h-9 w-24 font-mono uppercase"
              value={resolveFrom}
              onChange={(e) => setResolveFrom(e.target.value)}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="fx-to" className="text-xs text-muted-foreground">
              目标币种
            </Label>
            <Input
              id="fx-to"
              className="h-9 w-24 font-mono uppercase"
              value={resolveTo}
              onChange={(e) => setResolveTo(e.target.value)}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="fx-date" className="text-xs text-muted-foreground">
              生效基准日
            </Label>
            <Input
              id="fx-date"
              type="date"
              className="h-9 w-40"
              value={resolveDate}
              onChange={(e) => setResolveDate(e.target.value)}
            />
          </div>
          <Button
            size="sm"
            variant="outline"
            className="h-9 rounded-lg"
            disabled={resolving || !resolveFrom.trim() || !resolveTo.trim()}
            onClick={handleResolve}
          >
            {resolving ? "查询中..." : "查询汇率"}
          </Button>
          {resolved && (
            <div className="bg-b2-paper flex flex-wrap items-center gap-3 rounded-md border px-3 py-1.5 text-sm">
              <span className="font-mono font-semibold">
                1 {resolved.fromCurrency} = {resolved.rate} {resolved.toCurrency}
              </span>
              <span className="text-muted-foreground text-xs">
                生效日 {resolved.effectiveDate} · {ExchangeRateSourceLabels[resolved.source]}
                {resolved.inverted ? "（反向折算）" : ""}
              </span>
            </div>
          )}
          {resolveError && <span className="text-sm text-destructive">{resolveError}</span>}
        </div>
      </div>

      {/* 筛选条 */}
      <div className="flex flex-wrap items-center gap-2">
        <Input
          className="h-9 w-32 font-mono uppercase"
          placeholder="源币种 如 USD"
          value={fromFilter}
          onChange={(e) => {
            setFromFilter(e.target.value)
            setPage(0)
          }}
        />
        <Input
          className="h-9 w-32 font-mono uppercase"
          placeholder="目标币种 如 CNY"
          value={toFilter}
          onChange={(e) => {
            setToFilter(e.target.value)
            setPage(0)
          }}
        />
        <select
          className="h-9 rounded-md border bg-background px-3 text-sm"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value)
            setPage(0)
          }}
        >
          <option value="">全部状态</option>
          <option value="1">启用</option>
          <option value="0">停用</option>
        </select>
      </div>

      <B2Table<ExchangeRateResponse>
        columns={[
          {
            key: "pair",
            header: "币种对",
            cell: (r) => (
              <span className="font-mono text-xs font-medium">
                {r.fromCurrency} → {r.toCurrency}
              </span>
            ),
          },
          {
            key: "rate",
            header: "汇率",
            className: "text-right",
            cell: (r) => <span className="font-mono">{String(r.rate)}</span>,
          },
          {
            key: "effectiveDate",
            header: "生效日期",
            cell: (r) => <span className="font-mono text-xs">{r.effectiveDate}</span>,
          },
          {
            key: "source",
            header: "来源",
            cell: (r) => ExchangeRateSourceLabels[r.source] ?? r.source,
          },
          {
            key: "remark",
            header: "备注",
            cell: (r) => <span className="text-muted-foreground text-xs">{r.remark || "—"}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (r) => (
              <B2Badge status={r.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "操作",
            className: "text-right",
            cell: (r) => (
              <PermissionGate permission="base:exchange_rate:write">
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    setEditTarget(r)
                    setDialogOpen(true)
                  }}
                >
                  编辑
                </Button>
              </PermissionGate>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(r) => `${r.id ?? `${r.fromCurrency}-${r.toCurrency}-${r.effectiveDate}`}`}
        emptyText="暂无汇率记录"
      />

      <ExchangeRateDialog
        open={dialogOpen}
        onOpenChange={setDialogOpen}
        initial={editTarget}
        onSaved={refresh}
      />
    </div>
  )
}

function ExchangeRateDialog({
  open,
  onOpenChange,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: ExchangeRateResponse | null
  onSaved: () => void
}) {
  const isEdit = initial !== null
  const [fromCurrency, setFromCurrency] = useState("USD")
  const [toCurrency, setToCurrency] = useState("CNY")
  const [rate, setRate] = useState("")
  const [effectiveDate, setEffectiveDate] = useState(todayIso())
  const [status, setStatus] = useState(1)
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setFromCurrency(initial.fromCurrency)
      setToCurrency(initial.toCurrency)
      setRate(String(initial.rate))
      setEffectiveDate(initial.effectiveDate)
      setStatus(initial.status)
      setRemark(initial.remark ?? "")
    } else {
      setFromCurrency("USD")
      setToCurrency("CNY")
      setRate("")
      setEffectiveDate(todayIso())
      setStatus(1)
      setRemark("")
    }
  }, [open, initial])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const numRate = Number(rate)
    if (!Number.isFinite(numRate) || numRate <= 0) {
      setError("汇率必须大于 0")
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial?.id != null) {
        await updateExchangeRate(initial.id, {
          rate: numRate,
          effectiveDate,
          status,
          remark: remark.trim() || null,
        })
        toast.success("汇率已更新")
      } else {
        await createExchangeRate({
          fromCurrency: fromCurrency.trim().toUpperCase(),
          toCurrency: toCurrency.trim().toUpperCase(),
          rate: numRate,
          effectiveDate,
          remark: remark.trim() || null,
        })
        toast.success("汇率已新增")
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
          <DialogTitle>{isEdit ? "编辑汇率" : "新增汇率"}</DialogTitle>
          <DialogDescription>
            {isEdit ? "币种对不可变更，可更新汇率值、生效日及启停状态" : "维护某生效日期的基准汇率"}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="er-from">源币种 *</Label>
              <Input
                id="er-from"
                className="font-mono uppercase"
                value={fromCurrency}
                onChange={(e) => setFromCurrency(e.target.value)}
                disabled={isEdit}
                required
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="er-to">目标币种 *</Label>
              <Input
                id="er-to"
                className="font-mono uppercase"
                value={toCurrency}
                onChange={(e) => setToCurrency(e.target.value)}
                disabled={isEdit}
                required
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <Label htmlFor="er-rate">汇率 *</Label>
              <Input
                id="er-rate"
                type="number"
                step="0.000001"
                min="0.000001"
                value={rate}
                onChange={(e) => setRate(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="er-date">生效日期 *</Label>
              <Input
                id="er-date"
                type="date"
                value={effectiveDate}
                onChange={(e) => setEffectiveDate(e.target.value)}
                required
              />
            </div>
          </div>
          {isEdit && (
            <div className="space-y-1">
              <Label htmlFor="er-status">状态</Label>
              <select
                id="er-status"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={status}
                onChange={(e) => setStatus(Number(e.target.value))}
              >
                <option value={1}>启用</option>
                <option value={0}>停用</option>
              </select>
            </div>
          )}
          <div className="space-y-1">
            <Label htmlFor="er-remark">备注</Label>
            <Input
              id="er-remark"
              value={remark}
              onChange={(e) => setRemark(e.target.value)}
              placeholder="可选"
            />
          </div>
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
