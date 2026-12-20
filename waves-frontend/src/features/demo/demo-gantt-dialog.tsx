import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import type { ActionLogEntry, DocumentTimeline } from "@/lib/schemas/demo"
import { cn } from "@/lib/utils"
import { ArrowLeftIcon, RefreshCwIcon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"

export interface GanttRow {
  id: string
  startMs: number
  endMs: number
  thinkMs: number
  apiMs: number
  durationMs: number
  waitMs: number | null
  worker: string
  role: string
  action: string
  docCode: string
  fromStatus: string | null
  toStatus: string | null
  stageLabel: string | null
  result: string
  errorCode: number | null
  errorMsg: string | null
  traceId: string | null
}

function formatClockMs(ms: number): string {
  if (!Number.isFinite(ms) || ms <= 0) return "-"
  const d = new Date(ms)
  const hh = String(d.getHours()).padStart(2, "0")
  const mm = String(d.getMinutes()).padStart(2, "0")
  const ss = String(d.getSeconds()).padStart(2, "0")
  const mmm = String(d.getMilliseconds()).padStart(3, "0")
  return `${hh}:${mm}:${ss}.${mmm}`
}

function isFailedResult(result: string): boolean {
  return result !== "SUCCESS" && result !== "SKIPPED" && result !== "INJECTED"
}

function apiBarColorClass(result: string): string {
  if (result === "SUCCESS") return "bg-emerald-500"
  if (result === "INJECTED") return "bg-amber-500"
  return "bg-rose-500"
}

function resultBadgeVariant(result: string): "default" | "secondary" | "destructive" {
  if (result === "SUCCESS") return "default"
  if (result === "INJECTED" || result === "SKIPPED") return "secondary"
  return "destructive"
}

function normalizeRoleActions(actions: ActionLogEntry[]): GanttRow[] {
  return actions
    .map((act, idx) => {
      const parsedEnd = Date.parse(act.timestamp)
      const endMs = Number.isFinite(parsedEnd) ? parsedEnd : Date.now()
      const thinkMs = Math.max(0, act.thinkMs)
      const apiMs = Math.max(0, act.apiMs)
      const durationMs = thinkMs + apiMs
      return {
        id: `role-${act.docCode}-${act.timestamp}-${idx}`,
        startMs: endMs - durationMs,
        endMs,
        thinkMs,
        apiMs,
        durationMs,
        waitMs: act.waitMs,
        worker: act.worker || act.role,
        role: act.role,
        action: act.action,
        docCode: act.docCode,
        fromStatus: act.fromStatus,
        toStatus: act.toStatus,
        stageLabel: null,
        result: act.result,
        errorCode: act.errorCode,
        errorMsg: act.errorMsg,
        traceId: act.traceId,
      }
    })
    .sort((a, b) => a.startMs - b.startMs || a.endMs - b.endMs)
}

function normalizeTimeline(timeline: DocumentTimeline | null): GanttRow[] {
  if (!timeline) return []
  return timeline.stages
    .map((st, idx) => {
      const parsedEnd = Date.parse(st.timestamp)
      const endMs = Number.isFinite(parsedEnd) ? parsedEnd : Date.now()
      const thinkMs = Math.max(0, st.thinkMs)
      const apiMs = Math.max(0, st.apiMs)
      const durationMs = Math.max(st.durationMs, thinkMs + apiMs)
      const effectiveApiMs = thinkMs + apiMs > 0 ? apiMs : durationMs
      return {
        id: `doc-${st.timestamp}-${idx}`,
        startMs: endMs - durationMs,
        endMs,
        thinkMs,
        apiMs: effectiveApiMs,
        durationMs,
        waitMs: null,
        worker: st.worker || st.role,
        role: st.role,
        action: st.action,
        docCode: timeline.docCode,
        fromStatus: null,
        toStatus: st.stage,
        stageLabel: st.stage,
        result: st.result,
        errorCode: st.errorCode,
        errorMsg: st.errorMsg,
        traceId: st.traceId,
      }
    })
    .sort((a, b) => a.startMs - b.startMs || a.endMs - b.endMs)
}

export function DemoGanttDialog({
  open,
  onOpenChange,
  mode,
  role,
  roleActions,
  timeline,
  initialOnlyFailed = false,
  canReturnToRole = false,
  onReturnToRole,
  onSelectDoc,
  onRefreshRole,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  mode: "role" | "doc"
  role: string | null
  roleActions: ActionLogEntry[]
  timeline: DocumentTimeline | null
  initialOnlyFailed?: boolean
  canReturnToRole?: boolean
  onReturnToRole?: () => void
  onSelectDoc: (docCode: string) => void
  onRefreshRole?: () => void
}) {
  const [onlyFailed, setOnlyFailed] = useState(initialOnlyFailed)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const viewKey = `${mode}:${role ?? ""}:${timeline?.docCode ?? ""}:${String(initialOnlyFailed)}`

  useEffect(() => {
    if (!viewKey) return
    setOnlyFailed(initialOnlyFailed)
    setSelectedId(null)
  }, [viewKey, initialOnlyFailed])

  const allRows = useMemo(
    () => (mode === "role" ? normalizeRoleActions(roleActions) : normalizeTimeline(timeline)),
    [mode, roleActions, timeline],
  )

  const failedCount = useMemo(
    () => allRows.filter((row) => isFailedResult(row.result)).length,
    [allRows],
  )

  const visibleRows = useMemo(
    () =>
      mode === "role" && onlyFailed ? allRows.filter((r) => isFailedResult(r.result)) : allRows,
    [allRows, mode, onlyFailed],
  )

  const { minStartMs, spanMs, ticks } = useMemo(() => {
    if (visibleRows.length === 0) {
      return { minStartMs: 0, spanMs: 1000, ticks: [] as number[] }
    }
    const min = Math.min(...visibleRows.map((r) => r.startMs))
    const max = Math.max(...visibleRows.map((r) => r.endMs))
    const span = Math.max(1000, max - min)
    return {
      minStartMs: min,
      spanMs: span,
      ticks: [0, 0.25, 0.5, 0.75, 1].map((ratio) => min + span * ratio),
    }
  }, [visibleRows])

  const selectedRow = useMemo(() => {
    if (!selectedId) {
      return (
        visibleRows.find((r) => isFailedResult(r.result)) ??
        visibleRows[visibleRows.length - 1] ??
        null
      )
    }
    return visibleRows.find((r) => r.id === selectedId) ?? null
  }, [selectedId, visibleRows])

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[85vh] max-w-5xl flex-col overflow-hidden">
        <DialogHeader>
          <div className="flex flex-wrap items-center justify-between gap-2 pr-6">
            <div>
              <DialogTitle className="flex items-center gap-2">
                {mode === "doc" && canReturnToRole && onReturnToRole && (
                  <Button size="sm" variant="ghost" className="h-7 px-2" onClick={onReturnToRole}>
                    <ArrowLeftIcon className="mr-1 size-3.5" />
                    返回角色甘特图
                  </Button>
                )}
                <span>
                  {mode === "role"
                    ? `角色甘特图流水：${role ?? "-"}`
                    : `单据全链路甘特图：${timeline?.docCode ?? "-"}`}
                </span>
              </DialogTitle>
              <DialogDescription className="mt-1">
                {mode === "role"
                  ? "按实际执行时间展示最近 50 条动作（浅灰段=思考耗时，实色段=接口耗时）；点击行查看详情与完整错误信息。"
                  : timeline
                    ? `${timeline.docType} · 当前状态 ${timeline.currentStatus}${timeline.stuck ? " · 卡点告警" : ""} · 共 ${timeline.stages.length} 个阶段`
                    : "未找到该单据的追踪记录"}
              </DialogDescription>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              {mode === "role" && (
                <>
                  <Button
                    size="sm"
                    variant={!onlyFailed ? "default" : "outline"}
                    onClick={() => setOnlyFailed(false)}
                  >
                    全部 ({allRows.length})
                  </Button>
                  <Button
                    size="sm"
                    variant={onlyFailed ? "destructive" : "outline"}
                    onClick={() => setOnlyFailed(true)}
                  >
                    仅失败 ({failedCount})
                  </Button>
                  {onRefreshRole && (
                    <Button size="sm" variant="outline" onClick={onRefreshRole}>
                      <RefreshCwIcon className="mr-1 size-3.5" />
                      刷新
                    </Button>
                  )}
                </>
              )}
            </div>
          </div>
        </DialogHeader>

        <div className="flex items-center gap-4 text-[11px] text-muted-foreground">
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block h-2.5 w-4 rounded-xs bg-slate-300" />
            思考耗时 (thinkMs)
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block h-2.5 w-4 rounded-xs bg-emerald-500" />
            成功 (apiMs)
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block h-2.5 w-4 rounded-xs bg-rose-500" />
            失败 (BIZ/HTTP)
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block h-2.5 w-4 rounded-xs bg-amber-500" />
            混沌注入
          </span>
        </div>

        <div className="min-h-0 flex-1 overflow-y-auto rounded-lg border">
          {visibleRows.length === 0 ? (
            <div className="text-muted-foreground py-12 text-center text-xs">
              {onlyFailed ? "当前没有失败记录。" : "暂无执行记录。"}
            </div>
          ) : (
            <div className="min-w-[740px]">
              {/* Time axis header */}
              <div className="bg-muted/50 sticky top-0 z-10 grid grid-cols-[270px_1fr] items-center border-b px-3 py-2 text-[11px]">
                <div className="text-muted-foreground font-medium">开始时间 · 执行者 · 动作</div>
                <div className="relative h-4">
                  {ticks.map((tick, idx) => {
                    const pct = (idx / (ticks.length - 1)) * 100
                    return (
                      <span
                        key={`axis-${tick}`}
                        className="text-muted-foreground absolute top-0 font-mono"
                        style={{
                          left: `${pct}%`,
                          transform:
                            idx === 0
                              ? "translateX(0)"
                              : idx === ticks.length - 1
                                ? "translateX(-100%)"
                                : "translateX(-50%)",
                        }}
                      >
                        {formatClockMs(tick)}
                      </span>
                    )
                  })}
                </div>
              </div>

              {/* Rows */}
              <div className="divide-y">
                {visibleRows.map((row) => {
                  const leftPct = Math.max(
                    0,
                    Math.min(99.5, ((row.startMs - minStartMs) / spanMs) * 100),
                  )
                  const totalWidthPct = Math.max(
                    0.6,
                    Math.min(100 - leftPct, (row.durationMs / spanMs) * 100),
                  )
                  const thinkRatio = row.durationMs > 0 ? row.thinkMs / row.durationMs : 0
                  const thinkPct = totalWidthPct * thinkRatio
                  const apiPct = Math.max(0, totalWidthPct - thinkPct)
                  const selected = selectedRow?.id === row.id
                  const failed = isFailedResult(row.result)

                  return (
                    <div
                      key={row.id}
                      className={cn(
                        "hover:bg-muted/40 grid grid-cols-[270px_1fr] items-center gap-2 px-3 py-2 text-xs transition-colors",
                        selected && "bg-muted/70",
                        failed && !selected && "bg-rose-50/40",
                      )}
                    >
                      <div className="min-w-0 space-y-0.5">
                        <div className="flex items-center gap-1.5">
                          <span className="text-muted-foreground font-mono text-[11px]">
                            {formatClockMs(row.startMs)}
                          </span>
                          <Badge
                            variant={resultBadgeVariant(row.result)}
                            className="px-1.5 py-0 text-[10px]"
                          >
                            {row.stageLabel ?? row.result}
                          </Badge>
                          <span className="text-muted-foreground truncate font-mono text-[11px]">
                            {mode === "doc" ? `${row.role}` : row.worker}
                          </span>
                        </div>
                        <div className="flex items-center gap-1.5 truncate">
                          <button
                            type="button"
                            className="font-mono font-medium hover:underline"
                            onClick={() => setSelectedId(row.id)}
                          >
                            {row.action}
                          </button>
                          {mode === "role" && (
                            <button
                              type="button"
                              className="truncate font-mono text-[11px] text-blue-600 hover:underline"
                              onClick={() => onSelectDoc(row.docCode)}
                            >
                              {row.docCode}
                            </button>
                          )}
                        </div>
                      </div>

                      <button
                        type="button"
                        onClick={() => setSelectedId(row.id)}
                        className="min-w-0 space-y-1 text-left"
                      >
                        <div className="bg-muted/40 relative h-5 w-full overflow-hidden rounded">
                          {ticks.slice(1, -1).map((tick) => (
                            <div
                              key={`grid-${tick}`}
                              className="bg-border/60 absolute inset-y-0 w-px"
                              style={{ left: `${((tick - minStartMs) / spanMs) * 100}%` }}
                            />
                          ))}
                          {row.thinkMs > 0 && (
                            <div
                              className="absolute top-1 h-3 rounded-l bg-slate-300"
                              style={{
                                left: `${leftPct}%`,
                                width: `${thinkPct}%`,
                                minWidth: "3px",
                              }}
                              title={`think ${row.thinkMs}ms`}
                            />
                          )}
                          <div
                            className={cn(
                              "absolute top-1 h-3",
                              row.thinkMs > 0 ? "rounded-r" : "rounded",
                              apiBarColorClass(row.result),
                            )}
                            style={{
                              left: `${leftPct + thinkPct}%`,
                              width: `${apiPct}%`,
                              minWidth: "4px",
                            }}
                            title={`api ${row.apiMs}ms`}
                          />
                        </div>
                        <div className="flex items-center justify-between gap-2 text-[11px]">
                          <div className="min-w-0 truncate">
                            {failed && (
                              <span className="font-mono text-rose-700">
                                err {row.errorCode ?? "HTTP"}
                                {row.errorMsg ? `: ${row.errorMsg}` : ""}
                              </span>
                            )}
                          </div>
                          <span className="text-muted-foreground shrink-0 font-mono">
                            {row.durationMs}ms
                          </span>
                        </div>
                      </button>
                    </div>
                  )
                })}
              </div>
            </div>
          )}
        </div>

        {/* Selected row detail panel */}
        {selectedRow && (
          <div className="bg-muted/30 shrink-0 space-y-2 rounded-lg border p-3 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <Badge variant={resultBadgeVariant(selectedRow.result)}>{selectedRow.result}</Badge>
                <span className="font-mono font-semibold">{selectedRow.action}</span>
                <span className="text-muted-foreground font-mono">
                  {formatClockMs(selectedRow.startMs)} → {formatClockMs(selectedRow.endMs)}
                </span>
              </div>
              {mode === "role" && (
                <Button
                  size="sm"
                  variant="outline"
                  className="h-7 text-xs"
                  onClick={() => onSelectDoc(selectedRow.docCode)}
                >
                  查看该单据全链路甘特图 →
                </Button>
              )}
            </div>
            <div className="text-muted-foreground flex flex-wrap gap-x-4 gap-y-1 font-mono text-[11px]">
              <span>角色: {selectedRow.role}</span>
              <span>工人: {selectedRow.worker}</span>
              <span>单据: {selectedRow.docCode}</span>
              {(selectedRow.fromStatus || selectedRow.toStatus) && (
                <span>
                  状态: {selectedRow.fromStatus ?? "-"} → {selectedRow.toStatus ?? "-"}
                </span>
              )}
              {selectedRow.waitMs !== null && <span>wait {selectedRow.waitMs}ms</span>}
              <span>think {selectedRow.thinkMs}ms</span>
              <span>api {selectedRow.apiMs}ms</span>
              {selectedRow.traceId && <span>trace {selectedRow.traceId}</span>}
            </div>
            {(selectedRow.errorCode !== null || selectedRow.errorMsg) && (
              <div className="rounded border border-rose-200 bg-rose-50 px-2.5 py-1.5 font-mono text-[11px] break-all text-rose-800">
                错误原因 [{selectedRow.errorCode ?? "HTTP"}]：{selectedRow.errorMsg ?? "无详细信息"}
              </div>
            )}
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
