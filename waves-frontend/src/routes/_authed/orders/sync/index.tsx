import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2ErrorCard, B2PageHeader, B2Table, SectionTitle } from "@/features/common/b2"
import { useSyncStatus, useTriggerPlatformSync } from "@/lib/queries/use-sync"
import { SalesPlatformLabels } from "@/lib/schemas/common"
import { SYNC_PLATFORMS, type SalesPlatform, type SyncSnapshot } from "@/lib/schemas/sync"
import { cn } from "@/lib/utils"
import { Link, createFileRoute } from "@tanstack/react-router"
import { Loader2Icon, PlayIcon, RefreshCwIcon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/sync/")({
  component: OrderSyncPage,
})

interface TriggerLogEntry {
  id: string
  triggeredAt: string
  platform: SalesPlatform
  published: number | null
  status: "SUCCESS" | "PENDING" | "FAILED"
  note: string
}

const SYNC_CARD_BADGE_LABELS: Record<string, string> = {
  ACTIVE: "运行中",
  EXCEPTION: "存在失败",
  PENDING: "待调度 / 未启用",
}

const TRIGGER_LOG_LABELS: Record<string, string> = {
  SUCCESS: "投递成功",
  PENDING: "无新订单",
  FAILED: "触发失败",
}

function formatDateTimeWithSeconds(iso: string | null | undefined): string {
  if (!iso) return "—"
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  })
}

function OrderSyncPage() {
  const [autoRefresh, setAutoRefresh] = useState(true)
  const [triggerLogs, setTriggerLogs] = useState<TriggerLogEntry[]>([])

  const statusQuery = useSyncStatus(autoRefresh)
  const triggerMutation = useTriggerPlatformSync()
  const triggeringPlatform = triggerMutation.isPending ? triggerMutation.variables : undefined

  const statusMap = statusQuery.data ?? {}
  // 有最近快照的平台优先展示，其余按枚举顺序排列
  const orderedPlatforms = [...SYNC_PLATFORMS].sort((a, b) => {
    const hasA = Boolean(statusMap[a])
    const hasB = Boolean(statusMap[b])
    if (hasA === hasB) return 0
    return hasA ? -1 : 1
  })

  async function handleTrigger(platform: SalesPlatform) {
    const label = SalesPlatformLabels[platform] ?? platform
    const triggeredAt = new Date().toISOString()
    try {
      const published = await triggerMutation.mutateAsync(platform)
      const status: TriggerLogEntry["status"] = published > 0 ? "SUCCESS" : "PENDING"
      const note = published > 0 ? "已成功拉取并投递至 Kafka" : "本轮无新订单或未启用该平台同步器"
      if (published > 0) {
        toast.success(`已触发 ${label} 同步，成功投递 ${published} 笔订单`)
      } else {
        toast.info(`已触发 ${label} 同步，本轮投递 0 笔订单（暂无新单或未启用该平台同步器）`)
      }
      setTriggerLogs((prev) =>
        [
          {
            id: `${triggeredAt}-${platform}-${Math.random().toString(36).slice(2, 7)}`,
            triggeredAt,
            platform,
            published,
            status,
            note,
          },
          ...prev,
        ].slice(0, 20),
      )
    } catch (err) {
      const message = err instanceof Error ? err.message : "手动触发失败"
      toast.error(`${label} 同步失败：${message}`)
      setTriggerLogs((prev) =>
        [
          {
            id: `${triggeredAt}-${platform}-${Math.random().toString(36).slice(2, 7)}`,
            triggeredAt,
            platform,
            published: null,
            status: "FAILED" as const,
            note: message,
          },
          ...prev,
        ].slice(0, 20),
      )
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="平台订单同步"
        actions={
          <>
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              onClick={() => setAutoRefresh((v) => !v)}
            >
              <span
                className={cn(
                  "mr-1.5 inline-block size-2 rounded-full",
                  autoRefresh ? "bg-emerald-500" : "bg-muted-foreground/40",
                )}
              />
              {autoRefresh ? "自动刷新（5s）" : "自动刷新：关"}
            </Button>
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              disabled={statusQuery.isFetching}
              onClick={() => statusQuery.refetch()}
            >
              <RefreshCwIcon
                className={cn("mr-1.5 size-3.5", statusQuery.isFetching && "animate-spin")}
              />
              刷新状态
            </Button>
            <Button size="sm" variant="outline" className="rounded-lg" asChild>
              <Link to="/orders/sales-orders">查看销售订单</Link>
            </Button>
          </>
        }
      />

      {statusQuery.isLoading ? (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
          {Array.from({ length: 3 }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架占位卡片
            <div key={i} className="rounded-xl border bg-card p-5 space-y-4">
              <div className="bg-muted h-5 w-1/2 animate-pulse rounded" />
              <div className="bg-muted h-16 animate-pulse rounded-lg" />
              <div className="bg-muted h-8 w-full animate-pulse rounded" />
            </div>
          ))}
        </div>
      ) : statusQuery.error ? (
        <B2ErrorCard
          message={
            statusQuery.error instanceof Error ? statusQuery.error.message : "加载平台同步状态失败"
          }
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
          {orderedPlatforms.map((platform) => (
            <PlatformSyncCard
              key={platform}
              platform={platform}
              snapshot={statusMap[platform]}
              busy={triggerMutation.isPending}
              triggering={triggeringPlatform === platform}
              onTrigger={() => handleTrigger(platform)}
            />
          ))}
        </div>
      )}

      <div>
        <SectionTitle note="当前会话内手动触发记录；投递至 Kafka 后由订单服务异步消费生成销售订单">
          手动触发记录
        </SectionTitle>
        <B2Table<TriggerLogEntry>
          columns={[
            {
              key: "triggeredAt",
              header: "触发时间",
              cell: (row) => (
                <span className="whitespace-nowrap font-mono text-xs">
                  {formatDateTimeWithSeconds(row.triggeredAt)}
                </span>
              ),
            },
            {
              key: "platform",
              header: "销售平台",
              cell: (row) => (
                <div className="flex items-center gap-2">
                  <span className="text-sm font-medium">
                    {SalesPlatformLabels[row.platform] ?? row.platform}
                  </span>
                  <span className="text-muted-foreground font-mono text-xs">{row.platform}</span>
                </div>
              ),
            },
            {
              key: "status",
              header: "执行结果",
              cell: (row) => <B2Badge status={row.status} labels={TRIGGER_LOG_LABELS} />,
            },
            {
              key: "published",
              header: "投递订单数",
              className: "text-right",
              cell: (row) => (
                <span className="font-mono text-xs">
                  {row.published !== null ? row.published : "—"}
                </span>
              ),
            },
            {
              key: "note",
              header: "结果说明",
              cell: (row) => <span className="text-muted-foreground text-xs">{row.note}</span>,
            },
          ]}
          data={triggerLogs}
          rowKey={(row) => row.id}
          emptyText="点击上方平台卡片中的「触发一轮拉单」可立即拉取并投递订单"
        />
      </div>
    </div>
  )
}

function PlatformSyncCard({
  platform,
  snapshot,
  busy,
  triggering,
  onTrigger,
}: {
  platform: SalesPlatform
  snapshot?: SyncSnapshot
  busy: boolean
  triggering: boolean
  onTrigger: () => void
}) {
  const badgeStatus = !snapshot ? "PENDING" : snapshot.failed > 0 ? "EXCEPTION" : "ACTIVE"
  const platformLabel = SalesPlatformLabels[platform] ?? platform

  return (
    <div className="rounded-xl border bg-card p-5 flex flex-col gap-4">
      <div className="flex items-start justify-between gap-2">
        <div>
          <div className="text-base font-semibold">{platformLabel}</div>
          <div className="text-muted-foreground font-mono text-xs">{platform}</div>
        </div>
        <B2Badge status={badgeStatus} labels={SYNC_CARD_BADGE_LABELS} />
      </div>

      <div className="grid grid-cols-3 gap-2 rounded-lg bg-muted/40 px-3 py-2.5">
        <div>
          <div className="text-muted-foreground text-[11px]">本轮拉取</div>
          <div className="font-mono text-base font-semibold">
            {snapshot ? snapshot.pulled : "—"}
          </div>
        </div>
        <div>
          <div className="text-muted-foreground text-[11px]">成功投递</div>
          <div
            className={cn(
              "font-mono text-base font-semibold",
              snapshot && snapshot.published > 0 && "text-emerald-600",
            )}
          >
            {snapshot ? snapshot.published : "—"}
          </div>
        </div>
        <div>
          <div className="text-muted-foreground text-[11px]">投递失败</div>
          <div
            className={cn(
              "font-mono text-base font-semibold",
              snapshot && snapshot.failed > 0 && "text-red-600",
            )}
          >
            {snapshot ? snapshot.failed : "—"}
          </div>
        </div>
      </div>

      <div className="space-y-1 text-xs">
        <div className="flex items-center justify-between gap-2">
          <span className="text-muted-foreground">最近轮次</span>
          <span className="font-mono">
            {snapshot ? formatDateTimeWithSeconds(snapshot.lastTickAt) : "尚无拉单记录"}
          </span>
        </div>
        <div className="flex items-center justify-between gap-2">
          <span className="text-muted-foreground">本轮耗时</span>
          <span className="font-mono">{snapshot ? `${snapshot.elapsedMs} ms` : "—"}</span>
        </div>
      </div>

      <PermissionGate permission="order:sync:trigger">
        <Button
          size="sm"
          variant={snapshot ? "default" : "outline"}
          className="mt-auto w-full rounded-lg"
          disabled={busy}
          onClick={onTrigger}
        >
          {triggering ? (
            <>
              <Loader2Icon className="mr-1.5 size-3.5 animate-spin" />
              拉单中…
            </>
          ) : (
            <>
              <PlayIcon className="mr-1.5 size-3.5" />
              触发一轮拉单
            </>
          )}
        </Button>
      </PermissionGate>
    </div>
  )
}
