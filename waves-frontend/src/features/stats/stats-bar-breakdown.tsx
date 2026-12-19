import { formatPercent } from "@/lib/schemas/stats"

export interface BreakdownItem {
  key: string
  label: string
  sublabel?: string
  valueText: string
  shareRate: number
}

const BAR_COLORS = [
  "var(--chart-1)",
  "var(--chart-2)",
  "var(--chart-3)",
  "var(--chart-4)",
  "var(--chart-5)",
]

export function StatsBarBreakdown({
  title,
  subtitle,
  items,
  emptyText,
  loading,
}: {
  title: string
  subtitle?: string
  items: BreakdownItem[]
  emptyText: string
  loading?: boolean
}) {
  return (
    <div className="border-b2-line bg-card rounded-xl border p-5">
      <div className="mb-4">
        <h3 className="text-b2-ink text-sm font-semibold">{title}</h3>
        {subtitle ? <p className="text-b2-muted text-xs">{subtitle}</p> : null}
      </div>
      {loading && items.length === 0 ? (
        <div className="text-b2-muted py-10 text-center text-xs">数据加载中...</div>
      ) : items.length === 0 ? (
        <div className="text-b2-muted py-10 text-center text-xs">{emptyText}</div>
      ) : (
        <div className="space-y-3">
          {items.map((item, idx) => {
            const pct = Math.max(0, Math.min(100, item.shareRate * 100))
            const color = BAR_COLORS[idx % BAR_COLORS.length]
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
                <div className="bg-b2-paper h-2 w-full overflow-hidden rounded-full">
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
