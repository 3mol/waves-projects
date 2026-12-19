import { formatPercent } from "@/lib/schemas/stats"
import type { ReactNode } from "react"

export interface BreakdownItem {
  key: string
  label: string
  sublabel?: string
  valueText: string
  shareRate: number
}

const TONE_RAMPS = {
  cobalt: ["#2456d6", "#426ee0", "#6388e9", "#88a5f0", "#afc3f6"],
  sky: ["#0284c7", "#0ea5e9", "#38bdf8", "#7dd3fc", "#bae6fd"],
} as const

export function StatsBarBreakdown({
  title,
  subtitle,
  headerAction,
  items,
  emptyText,
  loading,
  tone = "cobalt",
}: {
  title: string
  subtitle?: string
  headerAction?: ReactNode
  items: BreakdownItem[]
  emptyText: string
  loading?: boolean
  tone?: keyof typeof TONE_RAMPS
}) {
  const ramp = TONE_RAMPS[tone]
  return (
    <div className="border-b2-line bg-card rounded-xl border p-5">
      <div className="mb-4 flex items-start justify-between gap-2">
        <div className="min-w-0">
          <h3 className="text-b2-ink text-sm font-semibold">{title}</h3>
          {subtitle ? <p className="text-b2-muted text-xs">{subtitle}</p> : null}
        </div>
        {headerAction ? <div className="shrink-0">{headerAction}</div> : null}
      </div>
      {loading && items.length === 0 ? (
        <div className="text-b2-muted py-10 text-center text-xs">数据加载中...</div>
      ) : items.length === 0 ? (
        <div className="text-b2-muted py-10 text-center text-xs">{emptyText}</div>
      ) : (
        <div className="space-y-3">
          {items.map((item, idx) => {
            const pct = Math.max(0, Math.min(100, item.shareRate * 100))
            const color = ramp[Math.min(idx, ramp.length - 1)]
            return (
              <div key={item.key} className="space-y-1.5">
                <div className="flex items-center justify-between gap-2 text-xs">
                  <div className="min-w-0 truncate">
                    <span className="text-b2-ink font-medium">{item.label}</span>
                    {item.sublabel ? (
                      <span className="text-b2-muted ml-1.5 font-mono text-xs">
                        {item.sublabel}
                      </span>
                    ) : null}
                  </div>
                  <div className="shrink-0 font-mono text-xs">
                    <span className="text-b2-ink font-semibold">{item.valueText}</span>
                    <span className="text-b2-muted ml-1.5">{formatPercent(item.shareRate)}</span>
                  </div>
                </div>
                <div className="bg-b2-line-2 h-1.5 w-full overflow-hidden rounded-full">
                  <div
                    className="h-full rounded-full transition-all"
                    style={{ width: `${pct.toFixed(1)}%`, backgroundColor: color }}
                  />
                </div>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
