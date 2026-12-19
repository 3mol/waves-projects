import { cn } from "@/lib/utils"
import { ArrowDownRight, ArrowUpRight, Minus } from "lucide-react"

export function StatsKpiCard({
  label,
  value,
  subtitle,
  deltaPercent,
  loading,
  valueTone,
}: {
  label: string
  value: string
  subtitle?: string
  deltaPercent?: number | null
  loading?: boolean
  valueTone?: string
}) {
  const hasDelta =
    deltaPercent !== undefined && deltaPercent !== null && Number.isFinite(deltaPercent)
  const isPositive = hasDelta && deltaPercent > 0
  const isNegative = hasDelta && deltaPercent < 0

  return (
    <div className="border-b2-line bg-card rounded-xl border px-4 py-3.5 transition-shadow hover:shadow-xs">
      <div className="flex items-center justify-between gap-2">
        <span className="text-b2-muted text-xs font-semibold">{label}</span>
        {hasDelta ? (
          <span
            className={cn(
              "inline-flex items-center gap-0.5 rounded-full px-2 py-0.5 font-mono text-xs font-medium",
              isPositive && "bg-emerald-50 text-emerald-700",
              isNegative && "bg-rose-50 text-rose-700",
              !isPositive && !isNegative && "bg-b2-paper text-b2-muted",
            )}
          >
            {isPositive ? (
              <ArrowUpRight className="size-3" />
            ) : isNegative ? (
              <ArrowDownRight className="size-3" />
            ) : (
              <Minus className="size-3" />
            )}
            {deltaPercent > 0 ? "+" : ""}
            {deltaPercent.toFixed(1)}%
          </span>
        ) : null}
      </div>
      <div
        className={cn(
          "mt-1.5 font-mono text-2xl font-semibold tracking-tight",
          valueTone ?? "text-b2-ink",
        )}
      >
        {loading ? "—" : value}
      </div>
      {subtitle ? <div className="text-b2-muted mt-1 text-xs">{subtitle}</div> : null}
    </div>
  )
}
