import { Button } from "@/components/ui/button"
import { B2Badge } from "@/features/common/b2"
import { PublishActionLabels, type SpuPublishLogResponse } from "@/lib/schemas/spu-publish"
import { cn, formatDateTime } from "@/lib/utils"
import {
  CheckCircle2Icon,
  ChevronDownIcon,
  ChevronRightIcon,
  MinusCircleIcon,
  RotateCcwIcon,
  XCircleIcon,
} from "lucide-react"
import { useState } from "react"

const LOG_STATUS_LABELS: Record<string, string> = {
  PUBLISHING: "发布中",
  SUCCESS: "成功",
  FAILED: "失败",
}

interface SpuPublishLogsPanelProps {
  logs: SpuPublishLogResponse[]
  loading?: boolean
  retryingRequestId?: string | null
  onRetry?: (publishRequestId: string) => void
}

function formatTotalDuration(log: SpuPublishLogResponse): string {
  const sumMs = log.stepLogs.reduce((acc, s) => acc + (s.durationMs || 0), 0)
  if (sumMs > 0) {
    return sumMs >= 1000 ? `${(sumMs / 1000).toFixed(2)}s` : `${sumMs}ms`
  }
  if (log.finishedAt) {
    const start = new Date(log.startedAt).getTime()
    const end = new Date(log.finishedAt).getTime()
    if (!Number.isNaN(start) && !Number.isNaN(end) && end >= start) {
      const diff = end - start
      return diff >= 1000 ? `${(diff / 1000).toFixed(2)}s` : `${diff}ms`
    }
  }
  return "—"
}

export function SpuPublishLogsPanel({
  logs,
  loading,
  retryingRequestId,
  onRetry,
}: SpuPublishLogsPanelProps) {
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({})
  const [rawOpenIds, setRawOpenIds] = useState<Record<string, boolean>>({})

  if (loading) {
    return <div className="text-muted-foreground py-6 text-center text-xs">加载发布记录中…</div>
  }

  if (logs.length === 0) {
    return <div className="text-muted-foreground py-8 text-center text-xs">暂无发布记录</div>
  }

  return (
    <div className="space-y-2.5">
      {logs.map((log) => {
        const key = log.publishRequestId
        const isExpanded = Boolean(expandedIds[key])
        const isFailed = log.status === "FAILED"
        return (
          <div key={key} className="bg-background rounded-lg border p-3">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0 space-y-1">
                <div className="flex flex-wrap items-center gap-1.5">
                  <B2Badge status={log.status} labels={LOG_STATUS_LABELS} />
                  <span className="text-muted-foreground text-xs">
                    {PublishActionLabels[log.action] ?? log.action}
                  </span>
                  <span className="text-muted-foreground font-mono text-[11px]">
                    {formatDateTime(log.startedAt)}
                  </span>
                </div>
                {log.errorSummary && (
                  <p className="text-xs font-medium text-red-700">{log.errorSummary}</p>
                )}
              </div>
              <span className="text-muted-foreground shrink-0 font-mono text-[11px]">
                {formatTotalDuration(log)}
              </span>
            </div>

            <div className="mt-2 flex items-center justify-between gap-2">
              <button
                type="button"
                onClick={() => setExpandedIds((prev) => ({ ...prev, [key]: !prev[key] }))}
                className="text-muted-foreground hover:text-foreground inline-flex items-center gap-1 text-xs"
              >
                {isExpanded ? (
                  <ChevronDownIcon className="size-3.5" />
                ) : (
                  <ChevronRightIcon className="size-3.5" />
                )}
                {isExpanded ? "收起详情" : "查看详情"}
              </button>

              {isFailed && onRetry && (
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="h-7 gap-1 rounded-md px-2 text-xs"
                  disabled={retryingRequestId === key}
                  onClick={() => onRetry(key)}
                >
                  <RotateCcwIcon className="size-3" />
                  {retryingRequestId === key ? "重试中…" : "重试"}
                </Button>
              )}
            </div>

            {isExpanded && (
              <div className="mt-2.5 space-y-2 border-t pt-2.5">
                {log.stepLogs.length === 0 ? (
                  <div className="text-muted-foreground text-xs">暂无步骤详情</div>
                ) : (
                  <ol className="space-y-1.5">
                    {log.stepLogs.map((step, idx) => {
                      const rawKey = `${key}:${step.step}:${idx}`
                      const showRaw = Boolean(rawOpenIds[rawKey])
                      return (
                        <li
                          key={rawKey}
                          className="bg-muted/30 rounded-md border px-2.5 py-1.5 text-xs"
                        >
                          <div className="flex items-center justify-between gap-2">
                            <div className="flex items-center gap-1.5 font-medium">
                              {step.status === "SUCCESS" ? (
                                <CheckCircle2Icon className="size-3.5 text-emerald-600" />
                              ) : step.status === "FAILED" ? (
                                <XCircleIcon className="size-3.5 text-red-600" />
                              ) : (
                                <MinusCircleIcon className="text-muted-foreground size-3.5" />
                              )}
                              <span>{step.label}</span>
                              {step.httpStatus != null && (
                                <span className="bg-muted rounded px-1 font-mono text-[10px]">
                                  HTTP {step.httpStatus}
                                </span>
                              )}
                            </div>
                            <span className="text-muted-foreground font-mono text-[11px]">
                              {step.durationMs}ms
                            </span>
                          </div>
                          {step.detail && (
                            <div
                              className={cn(
                                "mt-0.5 pl-5 text-[11px]",
                                step.status === "FAILED" ? "text-red-700" : "text-muted-foreground",
                              )}
                            >
                              {step.detail}
                            </div>
                          )}
                          {step.rawError && (
                            <div className="mt-1 pl-5">
                              <button
                                type="button"
                                onClick={() =>
                                  setRawOpenIds((prev) => ({ ...prev, [rawKey]: !prev[rawKey] }))
                                }
                                className="text-muted-foreground hover:text-foreground underline text-[11px]"
                              >
                                {showRaw ? "隐藏原始返回" : "查看原始返回"}
                              </button>
                              {showRaw && (
                                <pre className="bg-background mt-1 max-h-40 overflow-auto rounded border p-2 font-mono text-[10px] whitespace-pre-wrap break-all">
                                  {step.rawError}
                                </pre>
                              )}
                            </div>
                          )}
                        </li>
                      )
                    })}
                  </ol>
                )}
              </div>
            )}
          </div>
        )
      })}
    </div>
  )
}
