import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import { B2Badge, InfoCard, SectionTitle } from "@/features/common/b2"
import {
  type OutboxRecord,
  OutboxStatusLabels,
  extractTraceIdFromTraceparent,
  formatPayloadJson,
} from "@/lib/schemas/ops"
import { formatDateTime } from "@/lib/utils"
import { CopyIcon, RotateCcwIcon } from "lucide-react"
import { toast } from "sonner"

export interface OutboxDetailSheetProps {
  record: OutboxRecord | null
  open: boolean
  onOpenChange: (open: boolean) => void
  retryPending?: boolean
  onRetry: (record: OutboxRecord) => void
}

async function copyText(text: string, successMsg: string) {
  try {
    if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    }
    toast.success(successMsg)
  } catch {
    toast.error("复制失败，请手动选中复制")
  }
}

export function OutboxDetailSheet({
  record,
  open,
  onOpenChange,
  retryPending = false,
  onRetry,
}: OutboxDetailSheetProps) {
  if (!record) {
    return (
      <Sheet open={open} onOpenChange={onOpenChange}>
        <SheetContent>
          <SheetHeader>
            <SheetTitle>Outbox 事件详情</SheetTitle>
          </SheetHeader>
        </SheetContent>
      </Sheet>
    )
  }

  const traceId = extractTraceIdFromTraceparent(record.traceparent)
  const payload = formatPayloadJson(record.payloadJson)

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="flex flex-col gap-0 p-0 sm:max-w-3xl">
        <SheetHeader className="px-6 py-4">
          <div className="flex flex-wrap items-center gap-2.5 pr-8">
            <SheetTitle className="font-mono text-base">Outbox 记录 #{record.id}</SheetTitle>
            <B2Badge status={record.status} labels={OutboxStatusLabels} />
          </div>
          <SheetDescription className="font-mono text-xs">
            {record.topic} · Key: {record.eventKey}
          </SheetDescription>
        </SheetHeader>

        <div className="flex-1 space-y-5 overflow-y-auto px-6 py-5">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <InfoCard label="目标 Topic">{record.topic}</InfoCard>
            <InfoCard label="事件 Key">{record.eventKey}</InfoCard>
            <InfoCard label="Event ID">{record.eventId}</InfoCard>
            <InfoCard label="已重试次数">{record.retryCount} 次</InfoCard>
            <InfoCard label="创建时间">{formatDateTime(record.createdAt)}</InfoCard>
            <InfoCard label="下次重试时间">{formatDateTime(record.nextRetryAt)}</InfoCard>
            <InfoCard label="发送完成时间">{formatDateTime(record.sentAt)}</InfoCard>
          </div>

          <InfoCard label="事件类型">
            <span className="break-all">{record.eventType}</span>
          </InfoCard>

          <div>
            <SectionTitle>链路追踪 (Trace)</SectionTitle>
            <div className="bg-muted/40 space-y-2 rounded-lg border p-3.5 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-muted-foreground">Trace ID：</span>
                {traceId ? (
                  <div className="flex items-center gap-2">
                    <code className="bg-background rounded border px-2 py-0.5 font-mono text-xs font-semibold">
                      {traceId}
                    </code>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 px-2 text-xs"
                      onClick={() =>
                        copyText(traceId, "已复制 TraceId，可前往 Grafana Tempo / Loki 检索")
                      }
                    >
                      <CopyIcon className="mr-1 size-3.5" />
                      复制 TraceId
                    </Button>
                  </div>
                ) : (
                  <span className="text-muted-foreground">未携带有效 W3C traceparent</span>
                )}
              </div>
              {record.traceparent ? (
                <div className="text-muted-foreground font-mono text-[11px] break-all">
                  traceparent: {record.traceparent}
                </div>
              ) : null}
            </div>
          </div>

          <div>
            <div className="mt-6 mb-2 flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h3 className="text-[13px] font-bold">消息体 (payloadJson)</h3>
                {!payload.isJson ? (
                  <Badge className="bg-amber-50 text-amber-700 hover:bg-amber-50">
                    非标准 JSON
                  </Badge>
                ) : null}
              </div>
              <Button
                type="button"
                size="sm"
                variant="outline"
                className="h-7 px-2 text-xs"
                onClick={() => copyText(payload.formatted, "已复制消息体内容")}
              >
                <CopyIcon className="mr-1 size-3.5" />
                复制消息体
              </Button>
            </div>
            <pre className="bg-muted/40 max-h-64 overflow-auto rounded-lg border p-3 font-mono text-xs leading-relaxed break-all whitespace-pre-wrap">
              {payload.formatted || "（空消息体）"}
            </pre>
          </div>

          {record.lastError ? (
            <div>
              <SectionTitle>最近投递错误</SectionTitle>
              <pre className="max-h-48 overflow-auto rounded-lg border border-red-200/80 bg-red-50/40 p-3 font-mono text-xs text-red-800 whitespace-pre-wrap break-all">
                {record.lastError}
              </pre>
            </div>
          ) : null}
        </div>

        <div className="bg-muted/30 flex items-center justify-end gap-2 border-t px-6 py-3.5">
          <Button
            type="button"
            disabled={record.status !== "DEAD" || retryPending}
            onClick={() => onRetry(record)}
          >
            <RotateCcwIcon className="mr-1.5 size-4" />
            {retryPending ? "提交重试中…" : "人工立即重试"}
          </Button>
        </div>
      </SheetContent>
    </Sheet>
  )
}
