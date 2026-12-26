import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import { B2Badge } from "@/features/common/b2"
import { formatPayloadJson } from "@/lib/schemas/ops"
import { type DocumentProjectionStatus, DocumentProjectionStatusLabels } from "@/lib/schemas/sync"
import { formatDateTime } from "@/lib/utils"
import { RotateCcwIcon } from "lucide-react"

export interface RawPayloadDocumentView {
  id: number | null
  title: string
  externalId: string
  shopCode: string
  salesPlatform: string
  adapterName: string
  projectionStatus: DocumentProjectionStatus
  payloadHash: string
  mapperVersion: number
  replayCount: number
  lastReplayedAt: string | null
  lastError: string | null
  rawPayload: string
  firstFetchedAt: string
  lastFetchedAt: string
}

export function RawPayloadSheet({
  doc,
  open,
  onOpenChange,
  replaying = false,
  onReplay,
}: {
  doc: RawPayloadDocumentView | null
  open: boolean
  onOpenChange: (open: boolean) => void
  replaying?: boolean
  onReplay: (doc: RawPayloadDocumentView) => void
}) {
  if (!doc) return null
  const formatted = formatPayloadJson(doc.rawPayload)

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent side="right" className="overflow-y-auto sm:max-w-2xl">
        <SheetHeader>
          <SheetTitle className="flex items-center gap-2">
            <span>{doc.title}</span>
            <B2Badge status={doc.projectionStatus} labels={DocumentProjectionStatusLabels} />
          </SheetTitle>
          <SheetDescription className="font-mono text-xs">
            {doc.shopCode} / {doc.salesPlatform} / {doc.externalId}
          </SheetDescription>
        </SheetHeader>

        <div className="space-y-4 px-4 pb-6">
          <div className="grid grid-cols-2 gap-3 rounded-lg border bg-muted/30 p-3 text-xs">
            <div>
              <div className="text-muted-foreground">适配器</div>
              <div className="font-mono">{doc.adapterName}</div>
            </div>
            <div>
              <div className="text-muted-foreground">映射版本 / 重放次数</div>
              <div className="font-mono">
                v{doc.mapperVersion} / {doc.replayCount} 次
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">首次拉取 / 最近拉取</div>
              <div className="font-mono">
                {formatDateTime(doc.firstFetchedAt)} / {formatDateTime(doc.lastFetchedAt)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">报文 SHA-256</div>
              <div className="truncate font-mono" title={doc.payloadHash}>
                {doc.payloadHash.slice(0, 16)}…
              </div>
            </div>
            {doc.lastReplayedAt && (
              <div className="col-span-2">
                <div className="text-muted-foreground">最近重放时间</div>
                <div className="font-mono">{formatDateTime(doc.lastReplayedAt)}</div>
              </div>
            )}
          </div>

          {doc.lastError && (
            <div className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-xs text-red-700">
              <span className="font-semibold">最近错误 / 跳过原因：</span>
              {doc.lastError}
            </div>
          )}

          <div className="flex items-center justify-between">
            <span className="text-sm font-medium">原始报文（PostgreSQL JSONB）</span>
            <PermissionGate permission="order:sync:replay">
              <Button
                size="sm"
                disabled={replaying || doc.id === null}
                onClick={() => onReplay(doc)}
              >
                <RotateCcwIcon className="mr-1.5 size-3.5" />
                {replaying ? "重放中…" : "重放至 ERP"}
              </Button>
            </PermissionGate>
          </div>

          <pre className="max-h-[60vh] overflow-auto rounded-lg border bg-zinc-950 p-3 font-mono text-xs leading-relaxed text-zinc-100">
            {formatted.formatted}
          </pre>
        </div>
      </SheetContent>
    </Sheet>
  )
}
