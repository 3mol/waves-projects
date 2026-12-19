import type { StatsTrendPoint } from "@/lib/schemas/stats"
import { cn, formatMoney } from "@/lib/utils"
import { useEffect, useMemo, useRef, useState } from "react"

type SeriesKey = "receivableBase" | "cogsBase" | "grossProfitBase" | "freightBase"

const SERIES_META: Array<{
  key: SeriesKey
  label: string
  color: string
  area?: boolean
}> = [
  { key: "receivableBase", label: "营收", color: "var(--chart-1)", area: true },
  { key: "cogsBase", label: "COGS", color: "var(--chart-4)" },
  { key: "grossProfitBase", label: "毛利", color: "var(--chart-2)" },
  { key: "freightBase", label: "运费", color: "var(--chart-5)" },
]

const DEFAULT_SVG_WIDTH = 760
const SVG_HEIGHT = 240
const PAD = { top: 20, right: 20, bottom: 34, left: 64 }

function formatCompactMoney(value: number): string {
  const abs = Math.abs(value)
  if (abs >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`
  if (abs >= 1_000) return `${(value / 1_000).toFixed(1)}k`
  return value.toFixed(0)
}

function shortDate(iso: string): string {
  return iso.length >= 10 ? iso.slice(5) : iso
}

export function StatsTrendChart({
  points,
  loading,
}: {
  points: StatsTrendPoint[]
  loading?: boolean
}) {
  const [hidden, setHidden] = useState<Partial<Record<SeriesKey, boolean>>>({})
  const [hoverIdx, setHoverIdx] = useState<number | null>(null)
  const containerRef = useRef<HTMLDivElement | null>(null)
  const [svgWidth, setSvgWidth] = useState(DEFAULT_SVG_WIDTH)

  useEffect(() => {
    const el = containerRef.current
    if (!el || typeof ResizeObserver === "undefined") return
    const updateWidth = (width: number) => {
      if (width > 0) {
        setSvgWidth(Math.max(480, Math.floor(width)))
      }
    }
    updateWidth(el.clientWidth)
    const observer = new ResizeObserver((entries) => {
      const entry = entries[0]
      if (entry) {
        updateWidth(entry.contentRect.width)
      }
    })
    observer.observe(el)
    return () => observer.disconnect()
  }, [])

  const activeSeries = useMemo(() => SERIES_META.filter((s) => !hidden[s.key]), [hidden])

  const { minVal, maxVal, yTicks } = useMemo(() => {
    let min = 0
    let max = 0
    for (const p of points) {
      for (const s of activeSeries) {
        const v = p[s.key]
        if (v < min) min = v
        if (v > max) max = v
      }
    }
    if (min === 0 && max === 0) {
      return { minVal: 0, maxVal: 100, yTicks: [0, 25, 50, 75, 100] }
    }
    const span = Math.max(max - min, 1)
    const niceMax = max + span * 0.1
    const niceMin = min < 0 ? min - span * 0.1 : 0
    const step = (niceMax - niceMin) / 4
    return {
      minVal: niceMin,
      maxVal: niceMax,
      yTicks: [0, 1, 2, 3, 4].map((i) => niceMin + step * i),
    }
  }, [points, activeSeries])

  const chartW = svgWidth - PAD.left - PAD.right
  const chartH = SVG_HEIGHT - PAD.top - PAD.bottom

  const xAt = (index: number) => {
    if (points.length <= 1) return PAD.left + chartW / 2
    return PAD.left + (index / (points.length - 1)) * chartW
  }

  const yAt = (value: number) => {
    const ratio = (value - minVal) / Math.max(maxVal - minVal, 1)
    return PAD.top + chartH - ratio * chartH
  }

  const xLabelStep = points.length <= 10 ? 1 : Math.ceil(points.length / 8)
  const hoveredPoint = hoverIdx !== null ? (points[hoverIdx] ?? null) : null

  return (
    <div className="border-b2-line bg-card rounded-xl border p-5">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="text-b2-ink text-sm font-semibold">经营收支趋势</h3>
          <p className="text-b2-muted text-xs">按日汇总应收营收、COGS 成本、毛利与运费支出</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {SERIES_META.map((s) => {
            const isOff = Boolean(hidden[s.key])
            return (
              <button
                key={s.key}
                type="button"
                onClick={() => setHidden((prev) => ({ ...prev, [s.key]: !prev[s.key] }))}
                className={cn(
                  "border-b2-line inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-medium transition-opacity",
                  isOff ? "bg-b2-paper text-b2-muted opacity-55" : "bg-card text-b2-ink",
                )}
              >
                <span
                  className="size-2.5 rounded-full"
                  style={{ backgroundColor: s.color }}
                  aria-hidden="true"
                />
                {s.label}
              </button>
            )
          })}
        </div>
      </div>

      {loading && points.length === 0 ? (
        <div className="bg-b2-paper flex h-[240px] items-center justify-center rounded-lg text-xs text-muted-foreground">
          趋势数据加载中...
        </div>
      ) : points.length === 0 ? (
        <div className="bg-b2-paper flex h-[240px] items-center justify-center rounded-lg text-xs text-muted-foreground">
          当前区间暂无经营趋势数据
        </div>
      ) : (
        <div ref={containerRef} className="relative">
          <svg
            viewBox={`0 0 ${svgWidth} ${SVG_HEIGHT}`}
            className="block h-[240px] w-full overflow-visible"
            role="img"
            onMouseLeave={() => setHoverIdx(null)}
          >
            <title>经营收支趋势折线图</title>
            <defs>
              <linearGradient id="statsRevenueAreaGrad" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="var(--chart-1)" stopOpacity="0.18" />
                <stop offset="100%" stopColor="var(--chart-1)" stopOpacity="0.01" />
              </linearGradient>
            </defs>

            {yTicks.map((tick) => {
              const y = yAt(tick)
              return (
                <g key={tick}>
                  <line
                    x1={PAD.left}
                    y1={y}
                    x2={svgWidth - PAD.right}
                    y2={y}
                    stroke="var(--color-b2-line-2)"
                    strokeWidth="1"
                  />
                  <text
                    x={PAD.left - 8}
                    y={y + 4}
                    textAnchor="end"
                    fontSize="12"
                    fill="var(--color-b2-muted)"
                    className="font-mono"
                  >
                    {formatCompactMoney(tick)}
                  </text>
                </g>
              )
            })}

            {activeSeries.map((s) => {
              const pathD = points
                .map(
                  (p, idx) =>
                    `${idx === 0 ? "M" : "L"}${xAt(idx).toFixed(1)},${yAt(p[s.key]).toFixed(1)}`,
                )
                .join(" ")
              const baselineY = yAt(Math.max(0, minVal))
              const areaD = `${pathD} L${xAt(points.length - 1).toFixed(1)},${baselineY.toFixed(1)} L${xAt(0).toFixed(1)},${baselineY.toFixed(1)} Z`

              return (
                <g key={s.key}>
                  {s.area && points.length > 1 ? (
                    <path d={areaD} fill="url(#statsRevenueAreaGrad)" />
                  ) : null}
                  <path
                    d={pathD}
                    fill="none"
                    stroke={s.color}
                    strokeWidth="2.2"
                    strokeLinejoin="round"
                    strokeLinecap="round"
                  />
                  {points.length <= 31
                    ? points.map((p, idx) => (
                        <circle
                          key={`${s.key}-${p.statDate}`}
                          cx={xAt(idx)}
                          cy={yAt(p[s.key])}
                          r={hoverIdx === idx ? 4.5 : 2.6}
                          fill={s.color}
                          stroke="white"
                          strokeWidth="1.2"
                        />
                      ))
                    : null}
                </g>
              )
            })}

            {points.map((p, idx) => {
              const showLabel = idx % xLabelStep === 0 || idx === points.length - 1
              const slotW = points.length <= 1 ? chartW : chartW / (points.length - 1)
              const hitX = points.length <= 1 ? PAD.left : xAt(idx) - slotW / 2
              return (
                <g key={`x-${p.statDate}`}>
                  {showLabel ? (
                    <text
                      x={xAt(idx)}
                      y={SVG_HEIGHT - 10}
                      textAnchor="middle"
                      fontSize="12"
                      fill="var(--color-b2-muted)"
                      className="font-mono"
                    >
                      {shortDate(p.statDate)}
                    </text>
                  ) : null}
                  <rect
                    x={Math.max(PAD.left, hitX)}
                    y={PAD.top}
                    width={Math.max(8, slotW)}
                    height={chartH}
                    fill="transparent"
                    onMouseEnter={() => setHoverIdx(idx)}
                    onFocus={() => setHoverIdx(idx)}
                    tabIndex={0}
                    aria-label={`${p.statDate} 营收 ${formatMoney(p.receivableBase)}`}
                  />
                </g>
              )
            })}

            {hoverIdx !== null ? (
              <line
                x1={xAt(hoverIdx)}
                y1={PAD.top}
                x2={xAt(hoverIdx)}
                y2={PAD.top + chartH}
                stroke="var(--color-b2-accent)"
                strokeWidth="1"
                strokeDasharray="4 3"
              />
            ) : null}
          </svg>

          {hoveredPoint && hoverIdx !== null ? (
            <div
              className="border-b2-line bg-card/95 pointer-events-none absolute top-2 z-10 min-w-[180px] rounded-lg border p-3 text-xs shadow-md backdrop-blur-xs"
              style={{
                left:
                  hoverIdx > points.length / 2
                    ? "auto"
                    : `${Math.min(72, (xAt(hoverIdx) / svgWidth) * 100 + 2)}%`,
                right:
                  hoverIdx > points.length / 2
                    ? `${Math.min(72, 100 - (xAt(hoverIdx) / svgWidth) * 100 + 2)}%`
                    : "auto",
              }}
            >
              <div className="text-b2-ink mb-1.5 font-mono font-semibold">
                {hoveredPoint.statDate}
              </div>
              <div className="space-y-1">
                {SERIES_META.map((s) => (
                  <div key={s.key} className="flex items-center justify-between gap-4">
                    <span className="text-b2-muted flex items-center gap-1.5">
                      <span
                        className="size-2 rounded-full"
                        style={{ backgroundColor: s.color }}
                        aria-hidden="true"
                      />
                      {s.label}
                    </span>
                    <span className="text-b2-ink font-mono font-medium">
                      ¥{formatMoney(hoveredPoint[s.key])}
                    </span>
                  </div>
                ))}
                <div className="border-b2-line-2 mt-1 flex items-center justify-between border-t pt-1">
                  <span className="text-b2-muted">订单数</span>
                  <span className="text-b2-ink font-mono">{hoveredPoint.orderCount}</span>
                </div>
              </div>
            </div>
          ) : null}
        </div>
      )}
    </div>
  )
}
