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
  type DeadLetterRecord,
  DltStatusLabels,
  extractTraceIdFromTraceparent,
  formatPayloadJson,
} from "@/lib/schemas/ops"
import { formatDateTime } from "@/lib/utils"
import { CopyIcon, RotateCcwIcon, ShieldBanIcon } from "lucide-react"
import { toast } from "sonner"

export interface DltDetailSheetProps {
  record: DeadLetterRecord | null
  open: boolean
  onOpenChange: (open: boolean) => void
  replayPending?: boolean
  ignorePending?: boolean
  onReplay: (record: DeadLetterRecord) => void
  onIgnore: (record: DeadLetterRecord) => void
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

export function DltDetailSheet({
  record,
  open,
  onOpenChange,
  replayPending = false,
  ignorePending = false,
  onReplay,
  onIgnore,
}: DltDetailSheetProps) {
  if (!record) {
    return (
      <Sheet open={open} onOpenChange={onOpenChange}>
        <SheetContent>
          <SheetHeader>
            <SheetTitle>死信详情</SheetTitle>
          </SheetHeader>
        </SheetContent>
      </Sheet>
    )
  }

  const traceId = extractTraceIdFromTraceparent(record.traceparent)
  const payload = formatPayloadJson(record.payloadJson)
  const isIgnored = record.status === "IGNORED"

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="flex flex-col gap-0 p-0 sm:max-w-3xl">
        <SheetHeader className="px-6 py-4">
          <div className="flex flex-wrap items-center gap-2.5 pr-8">
            <SheetTitle className="font-mono text-base">死信记录 #{record.id}</SheetTitle>
            <B2Badge status={record.status} labels={DltStatusLabels} />
          </div>
          <SheetDescription className="font-mono text-xs">
            {record.originalTopic} ({record.consumerGroup}) · P{record.originalPartition} @{" "}
            {record.originalOffset}
          </SheetDescription>
        </SheetHeader>

        <div className="flex-1 space-y-5 overflow-y-auto px-6 py-5">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <InfoCard label="原始 Topic">{record.originalTopic}</InfoCard>
            <InfoCard label="死信 Topic">{record.dltTopic}</InfoCard>
            <InfoCard label="消费组">{record.consumerGroup}</InfoCard>
            <InfoCard label="分区 / 位点">
              P{record.originalPartition} @ {record.originalOffset}
            </InfoCard>
            <InfoCard label="事件 Key">{record.eventKey ?? "—"}</InfoCard>
            <InfoCard label="Event ID">{record.eventId ?? "—"}</InfoCard>
            <InfoCard label="重放次数 / 最近重放">
              {record.replayCount} 次
              {record.replayedAt ? ` · ${formatDateTime(record.replayedAt)}` : ""}
            </InfoCard>
            <InfoCard label="归档时间">{formatDateTime(record.createdAt)}</InfoCard>
          </div>

          <InfoCard label="事件类型 (__TypeId__)">
            <span className="break-all">{record.eventType ?? "—"}</span>
          </InfoCard>

          {record.resolutionNote ? (
            <InfoCard label="忽略 / 处理备注">
              <span className="font-sans text-xs break-words">{record.resolutionNote}</span>
            </InfoCard>
          ) : null}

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
                    非 JSON 毒丸原始字节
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

          <div>
            <SectionTitle>异常堆栈</SectionTitle>
            <div className="space-y-2 rounded-lg border border-red-200/80 bg-red-50/40 p-3.5 text-xs">
              <div className="font-mono font-semibold text-red-700 break-all">
                {record.exceptionClass ?? "未知异常类"}
              </div>
              {record.exceptionMessage ? (
                <div className="text-red-800 break-words whitespace-pre-wrap">
                  {record.exceptionMessage}
                </div>
              ) : null}
              {record.stacktrace ? (
                <pre className="bg-background max-h-56 overflow-auto rounded border p-2.5 font-mono text-[11px] leading-relaxed text-slate-700 whitespace-pre-wrap break-all">
                  {record.stacktrace}
                </pre>
              ) : null}
            </div>
          </div>
        </div>

        <div className="bg-muted/30 flex items-center justify-end gap-2 border-t px-6 py-3.5">
          <Button
            type="button"
            variant="outline"
            disabled={isIgnored || replayPending || ignorePending}
            onClick={() => onIgnore(record)}
          >
            <ShieldBanIcon className="mr-1.5 size-4" />
            标记忽略
          </Button>
          <Button
            type="button"
            disabled={isIgnored || replayPending || ignorePending}
            onClick={() => onReplay(record)}
          >
            <RotateCcwIcon className="mr-1.5 size-4" />
            {replayPending ? "重放中…" : "重放此死信"}
          </Button>
        </div>
      </SheetContent>
    </Sheet>
  )
}
