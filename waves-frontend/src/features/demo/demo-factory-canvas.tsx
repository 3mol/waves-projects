import type { MockSyncStatus, RoleConfig, RoleRuntimeStats } from "@/lib/schemas/demo"
import { useEffect, useMemo, useRef } from "react"

export type DemoNodeId =
  | "mock_sync"
  | "order_reviewer"
  | "picker"
  | "packer"
  | "carrier"
  | "buyer"
  | "supplier"
  | "receiver"
  | "transfer_planner"
  | "transfer_ops"
  | "finance"
  | "task_user"

export interface DemoNodeMeta {
  id: DemoNodeId
  name: string
  icon: string
  zoneName: string
  x: number
  y: number
}

export const DEMO_NODE_META: DemoNodeMeta[] = [
  { id: "mock_sync", name: "Mock 下单器", icon: "⚡", zoneName: "订单入口", x: 120, y: 145 },
  { id: "order_reviewer", name: "审单员", icon: "🧐", zoneName: "订单入口", x: 120, y: 315 },
  { id: "picker", name: "拣货员", icon: "🛒", zoneName: "主仓履约", x: 325, y: 125 },
  { id: "packer", name: "打包交接", icon: "📦", zoneName: "主仓履约", x: 490, y: 125 },
  { id: "carrier", name: "承运商", icon: "🚚", zoneName: "主仓履约", x: 655, y: 125 },
  { id: "buyer", name: "采购员", icon: "📝", zoneName: "采购补给", x: 310, y: 350 },
  { id: "supplier", name: "供应商", icon: "🏭", zoneName: "采购补给", x: 430, y: 350 },
  { id: "receiver", name: "收货员", icon: "📥", zoneName: "采购补给", x: 550, y: 350 },
  {
    id: "transfer_planner",
    name: "调拨计划",
    icon: "🗺️",
    zoneName: "调拨补给",
    x: 665,
    y: 300,
  },
  { id: "transfer_ops", name: "调拨干线", icon: "🚛", zoneName: "调拨补给", x: 665, y: 400 },
  { id: "finance", name: "财务结算", icon: "💰", zoneName: "财务结算", x: 860, y: 145 },
  { id: "task_user", name: "任务中心", icon: "📊", zoneName: "任务中心", x: 860, y: 315 },
]

export const DEMO_NODE_MAP: Record<string, DemoNodeMeta> = Object.fromEntries(
  DEMO_NODE_META.map((m) => [m.id, m]),
)

const ZONES = [
  { id: "order", title: "① 订单入口区", x: 20, y: 20, w: 200, h: 430 },
  { id: "fulfill", title: "② 主仓履约流水线", x: 240, y: 20, w: 500, h: 210 },
  { id: "supply", title: "③ 采购与调拨补给区", x: 240, y: 250, w: 500, h: 200 },
  { id: "backoffice", title: "④ 财务结算与任务中心", x: 760, y: 20, w: 200, h: 430 },
]

const EDGES: Array<[DemoNodeId, DemoNodeId]> = [
  ["mock_sync", "order_reviewer"],
  ["order_reviewer", "picker"],
  ["picker", "packer"],
  ["packer", "carrier"],
  ["carrier", "finance"],
  ["picker", "buyer"],
  ["buyer", "supplier"],
  ["supplier", "receiver"],
  ["receiver", "picker"],
  ["transfer_planner", "transfer_ops"],
  ["transfer_ops", "finance"],
  ["finance", "task_user"],
]

const DOWNSTREAM: Partial<Record<DemoNodeId, DemoNodeId[]>> = {
  mock_sync: ["order_reviewer"],
  order_reviewer: ["picker"],
  picker: ["packer"],
  packer: ["carrier"],
  carrier: ["finance"],
  buyer: ["supplier"],
  supplier: ["receiver"],
  receiver: ["picker"],
  transfer_planner: ["transfer_ops"],
  transfer_ops: ["finance"],
  finance: ["task_user"],
}

interface Parcel {
  ax: number
  ay: number
  bx: number
  by: number
  t: number
  isErr: boolean
}

interface Bubble {
  text: string
  err: boolean
  ttl: number
  maxTtl: number
}

interface NodeAnimState {
  flashErr: number
  bubble: Bubble | null
}

const BASE_W = 980
const BASE_H = 470

function readCanvasTheme() {
  const cs = getComputedStyle(document.documentElement)
  const g = (name: string, fallback: string) => cs.getPropertyValue(name).trim() || fallback
  return {
    bg: g("--color-b2-paper", "#f7f8fa"),
    card: g("--card", "#ffffff"),
    border: g("--color-b2-line", "#d4d8df"),
    cardBorder: g("--color-b2-line-2", "#eef0f3"),
    fg: g("--color-b2-ink", "#1c1e21"),
    muted: g("--color-b2-muted", "#6b7078"),
    primary: g("--color-b2-accent", "#2456d6"),
    success: "#10b981",
    warning: "#f59e0b",
    error: "#ef4444",
  }
}

export function DemoFactoryCanvas({
  running,
  timeScale,
  roles,
  roleConfigs,
  mockSync,
  selectedNodeId,
  onSelectNode,
  liveTicker,
}: {
  running: boolean
  timeScale: number
  roles: RoleRuntimeStats[]
  roleConfigs: RoleConfig[]
  mockSync: MockSyncStatus | null
  selectedNodeId: string
  onSelectNode: (id: string) => void
  liveTicker: string
}) {
  const wrapRef = useRef<HTMLDivElement | null>(null)
  const canvasRef = useRef<HTMLCanvasElement | null>(null)

  const roleStatsMap = useMemo(() => new Map(roles.map((r) => [r.role, r])), [roles])
  const roleCfgMap = useMemo(() => new Map(roleConfigs.map((c) => [c.role, c])), [roleConfigs])

  const latestRef = useRef({
    running,
    timeScale,
    roleStatsMap,
    roleCfgMap,
    mockSync,
    selectedNodeId,
  })
  latestRef.current = { running, timeScale, roleStatsMap, roleCfgMap, mockSync, selectedNodeId }

  const prevCountsRef = useRef<Record<string, { completed: number; failed: number }>>({})
  const parcelsRef = useRef<Parcel[]>([])
  const animStatesRef = useRef<Record<string, NodeAnimState>>({})
  const needsDrawRef = useRef(true)

  useEffect(() => {
    needsDrawRef.current = true
  }, [])

  // Detect real deltas from backend stats to drive parcel/bubble animations
  useEffect(() => {
    needsDrawRef.current = true
    const prev = prevCountsRef.current
    const anims = animStatesRef.current
    const isFirst = Object.keys(prev).length === 0

    const spawn = (fromId: DemoNodeId, toId: DemoNodeId, isErr = false) => {
      const a = DEMO_NODE_MAP[fromId]
      const b = DEMO_NODE_MAP[toId]
      if (!a || !b) return
      if (parcelsRef.current.length > 40) {
        parcelsRef.current.shift()
      }
      parcelsRef.current.push({ ax: a.x, ay: a.y, bx: b.x, by: b.y, t: 0, isErr })
    }

    const trigger = (id: DemoNodeId, dDone: number, dFail: number) => {
      const st = anims[id] ?? { flashErr: 0, bubble: null }
      anims[id] = st
      if (dFail > 0) {
        st.flashErr = 2.0
        st.bubble = { text: dFail > 1 ? `ERR +${dFail}` : "ERR!", err: true, ttl: 2.0, maxTtl: 2.0 }
      } else if (dDone > 0) {
        st.bubble = { text: `+${dDone}`, err: false, ttl: 1.2, maxTtl: 1.2 }
        const targets = DOWNSTREAM[id] ?? []
        const count = Math.min(3, dDone)
        for (const tgt of targets) {
          for (let i = 0; i < count; i++) {
            spawn(id, tgt, false)
          }
        }
      }
    }

    for (const r of roles) {
      const old = prev[r.role]
      if (!isFirst && old) {
        const dDone = r.completed - old.completed
        const dFail = r.failed - old.failed
        if (dDone > 0 || dFail > 0) {
          trigger(r.role as DemoNodeId, Math.max(0, dDone), Math.max(0, dFail))
        }
      }
      prev[r.role] = { completed: r.completed, failed: r.failed }
    }

    if (mockSync?.stats) {
      const pub = mockSync.stats.published
      const fail = mockSync.stats.failed
      const old = prev.mock_sync
      if (!isFirst && old) {
        const dDone = pub - old.completed
        const dFail = fail - old.failed
        if (dDone > 0 || dFail > 0) {
          trigger("mock_sync", Math.max(0, dDone), Math.max(0, dFail))
        }
      }
      prev.mock_sync = { completed: pub, failed: fail }
    }
  }, [roles, mockSync])

  useEffect(() => {
    const canvas = canvasRef.current
    const wrap = wrapRef.current
    if (!canvas || !wrap) return
    const ctx = canvas.getContext("2d")
    if (!ctx) return

    let theme = readCanvasTheme()
    let themeObserver: MutationObserver | null = null
    if (typeof MutationObserver !== "undefined") {
      themeObserver = new MutationObserver(() => {
        theme = readCanvasTheme()
        needsDrawRef.current = true
      })
      themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ["class"],
      })
    }

    let scale = 1
    const resize = () => {
      const cssW = Math.max(680, wrap.clientWidth)
      scale = cssW / BASE_W
      const cssH = Math.round(BASE_H * scale)
      const dpr = window.devicePixelRatio || 1
      canvas.style.width = `${cssW}px`
      canvas.style.height = `${cssH}px`
      canvas.width = Math.round(cssW * dpr)
      canvas.height = Math.round(cssH * dpr)
      ctx.setTransform(dpr * scale, 0, 0, dpr * scale, 0, 0)
      needsDrawRef.current = true
    }

    resize()
    window.addEventListener("resize", resize)

    const drawRoundRect = (x: number, y: number, w: number, h: number, rad: number | number[]) => {
      ctx.beginPath()
      ctx.roundRect(x, y, w, h, rad)
    }

    let animTime = 0
    let lastTs = performance.now()
    let lastDrawTs = 0
    let rafId = 0

    const onVisibilityChange = () => {
      lastTs = performance.now()
      needsDrawRef.current = true
    }
    document.addEventListener("visibilitychange", onVisibilityChange)

    const frame = (now: number) => {
      rafId = requestAnimationFrame(frame)
      if (document.hidden) return

      const hasActiveAnims =
        parcelsRef.current.length > 0 ||
        Object.values(animStatesRef.current).some((st) => st.flashErr > 0 || st.bubble !== null)
      const snap = latestRef.current

      // Skip continuous redraws when paused and idle
      if (!snap.running && !hasActiveAnims && !needsDrawRef.current) {
        lastTs = now
        return
      }
      // Throttle canvas rendering to ~20fps to keep CPU/GPU usage low
      if (now - lastDrawTs < 50 && !needsDrawRef.current) {
        return
      }
      needsDrawRef.current = false
      const dt = Math.min(0.1, Math.max(0, (now - lastTs) / 1000))
      lastTs = now
      lastDrawTs = now
      const t = theme
      const speed = snap.running ? Math.min(4, Math.max(0.4, 1 / Math.max(0.2, snap.timeScale))) : 0

      if (snap.running) {
        animTime += dt
        for (let i = parcelsRef.current.length - 1; i >= 0; i--) {
          const p = parcelsRef.current[i]
          p.t += dt * 0.9 * Math.min(2.2, speed)
          if (p.t >= 1) {
            parcelsRef.current.splice(i, 1)
          }
        }
      }

      for (const id of Object.keys(animStatesRef.current)) {
        const st = animStatesRef.current[id]
        if (st.flashErr > 0) st.flashErr = Math.max(0, st.flashErr - dt)
        if (st.bubble) {
          st.bubble.ttl -= dt
          if (st.bubble.ttl <= 0) st.bubble = null
        }
      }

      ctx.clearRect(0, 0, BASE_W, BASE_H)

      // Blueprint grid (batched into a single stroke)
      ctx.fillStyle = t.bg
      ctx.fillRect(0, 0, BASE_W, BASE_H)
      ctx.strokeStyle = t.cardBorder
      ctx.lineWidth = 0.8
      ctx.beginPath()
      for (let gx = 0; gx < BASE_W; gx += 24) {
        ctx.moveTo(gx, 0)
        ctx.lineTo(gx, BASE_H)
      }
      for (let gy = 0; gy < BASE_H; gy += 24) {
        ctx.moveTo(0, gy)
        ctx.lineTo(BASE_W, gy)
      }
      ctx.stroke()

      // Zones
      for (const z of ZONES) {
        drawRoundRect(z.x, z.y, z.w, z.h, 12)
        ctx.fillStyle = t.card
        ctx.globalAlpha = 0.55
        ctx.fill()
        ctx.globalAlpha = 1
        ctx.strokeStyle = t.border
        ctx.lineWidth = 1.2
        ctx.setLineDash([6, 4])
        ctx.stroke()
        ctx.setLineDash([])

        ctx.fillStyle = t.muted
        ctx.font = "600 12px system-ui, sans-serif"
        ctx.textAlign = "left"
        ctx.fillText(z.title, z.x + 12, z.y + 20)
      }

      // Conveyor edges
      for (const [fromId, toId] of EDGES) {
        const a = DEMO_NODE_MAP[fromId]
        const b = DEMO_NODE_MAP[toId]
        if (!a || !b) continue
        ctx.beginPath()
        ctx.moveTo(a.x, a.y)
        ctx.lineTo(b.x, b.y)
        ctx.strokeStyle = t.border
        ctx.lineWidth = 3
        ctx.stroke()

        ctx.beginPath()
        ctx.moveTo(a.x, a.y)
        ctx.lineTo(b.x, b.y)
        ctx.strokeStyle = t.primary
        ctx.globalAlpha = snap.running ? 0.3 : 0.12
        ctx.lineWidth = 2
        ctx.setLineDash([6, 10])
        ctx.lineDashOffset = -animTime * 26 * speed
        ctx.stroke()
        ctx.setLineDash([])
        ctx.globalAlpha = 1
      }

      // Parcels
      for (const p of parcelsRef.current) {
        const x = p.ax + (p.bx - p.ax) * p.t
        const y = p.ay + (p.by - p.ay) * p.t
        drawRoundRect(x - 6, y - 6, 12, 12, 3)
        ctx.fillStyle = p.isErr ? t.error : t.primary
        ctx.fill()
        ctx.strokeStyle = t.card
        ctx.lineWidth = 1.5
        ctx.stroke()
      }

      // Workstations
      const { roleStatsMap: statsMap, roleCfgMap: cfgMap } = snap

      for (const node of DEMO_NODE_META) {
        const isMock = node.id === "mock_sync"
        const stats = isMock ? null : (statsMap.get(node.id) ?? null)
        const cfg = isMock ? null : (cfgMap.get(node.id) ?? null)
        const anim = animStatesRef.current[node.id]

        const enabled = isMock ? Boolean(snap.mockSync?.running) : (cfg?.enabled ?? true)
        const backlog = isMock ? 0 : (stats?.backlog ?? 0)
        const completed = isMock ? (snap.mockSync?.stats?.published ?? 0) : (stats?.completed ?? 0)
        const failed = isMock ? (snap.mockSync?.stats?.failed ?? 0) : (stats?.failed ?? 0)
        const cap = isMock ? 1 : (cfg?.capacity ?? stats?.capacity ?? 1)
        const active = isMock ? (snap.mockSync?.running ? 1 : 0) : (stats?.activeWorkers ?? 0)

        const isSel = node.id === snap.selectedNodeId
        const isBottleneck = !isMock && backlog >= 10
        const hasErr = Boolean(anim && anim.flashErr > 0) || (failed > 0 && completed === 0)

        const w = 108
        const h = 68
        const x = node.x - w / 2
        const y = node.y - h / 2

        if (isSel || isBottleneck || hasErr) {
          drawRoundRect(x - 4, y - 4, w + 8, h + 8, 14)
          ctx.strokeStyle = hasErr ? t.error : isBottleneck ? t.warning : t.primary
          ctx.lineWidth = 2.4
          ctx.globalAlpha = isSel ? 0.92 : 0.45 + 0.35 * Math.sin(animTime * 6)
          ctx.stroke()
          ctx.globalAlpha = 1
        }

        ctx.globalAlpha = enabled ? 1 : 0.62
        drawRoundRect(x, y, w, h, 10)
        ctx.fillStyle = t.card
        ctx.fill()
        ctx.strokeStyle = isSel ? t.primary : hasErr ? t.error : t.border
        ctx.lineWidth = isSel ? 2 : 1.2
        ctx.stroke()

        const statusColor = !enabled
          ? t.muted
          : hasErr
            ? t.error
            : isBottleneck
              ? t.warning
              : t.success
        drawRoundRect(x + 1, y + 1, w - 2, 5, [10, 10, 0, 0])
        ctx.fillStyle = statusColor
        ctx.fill()

        ctx.font = "17px system-ui, sans-serif"
        ctx.textAlign = "left"
        ctx.fillText(node.icon, x + 8, y + 32)
        ctx.fillStyle = t.fg
        ctx.font = "600 12px system-ui, sans-serif"
        ctx.fillText(node.name, x + 30, y + 29)

        // Worker dots
        const maxDots = Math.min(Math.max(cap, 1), 6)
        for (let i = 0; i < maxDots; i++) {
          ctx.beginPath()
          ctx.arc(x + 14 + i * 10, y + 50, 3.6, 0, Math.PI * 2)
          ctx.fillStyle = i < active ? t.primary : t.cardBorder
          ctx.fill()
        }

        // Done count
        ctx.fillStyle = failed > 0 && completed === 0 ? t.error : t.muted
        ctx.font = "600 12px ui-monospace, monospace"
        ctx.textAlign = "right"
        ctx.fillText(String(completed), x + w - 8, y + 54)

        // Backlog badge
        if (backlog > 0) {
          const text = backlog > 99 ? "99+" : String(backlog)
          const bw = text.length >= 3 ? 34 : 26
          const bx = x + w - bw + 4
          const by = y - 10
          drawRoundRect(bx, by, bw, 18, 9)
          ctx.fillStyle = isBottleneck ? t.warning : t.fg
          ctx.fill()
          ctx.fillStyle = t.card
          ctx.font = "700 11px ui-monospace, monospace"
          ctx.textAlign = "center"
          ctx.fillText(text, bx + bw / 2, by + 13)
        }

        ctx.globalAlpha = 1

        // Floating bubble
        if (anim?.bubble) {
          const ratio = 1 - anim.bubble.ttl / anim.bubble.maxTtl
          const lift = ratio * 16
          const bw = anim.bubble.err ? 48 : 30
          drawRoundRect(node.x - bw / 2, y - 28 - lift, bw, 18, 9)
          ctx.fillStyle = anim.bubble.err ? t.error : t.success
          ctx.globalAlpha = Math.min(1, anim.bubble.ttl * 1.5)
          ctx.fill()
          ctx.fillStyle = "#ffffff"
          ctx.font = "700 11px ui-monospace, monospace"
          ctx.textAlign = "center"
          ctx.fillText(anim.bubble.text, node.x, y - 15 - lift)
          ctx.globalAlpha = 1
        }
      }
    }

    rafId = requestAnimationFrame(frame)
    return () => {
      cancelAnimationFrame(rafId)
      themeObserver?.disconnect()
      document.removeEventListener("visibilitychange", onVisibilityChange)
      window.removeEventListener("resize", resize)
    }
  }, [])

  function handleCanvasClick(e: React.MouseEvent<HTMLCanvasElement>) {
    const canvas = canvasRef.current
    if (!canvas) return
    const rect = canvas.getBoundingClientRect()
    const sx = ((e.clientX - rect.left) / rect.width) * BASE_W
    const sy = ((e.clientY - rect.top) / rect.height) * BASE_H
    const hit = DEMO_NODE_META.find((n) => Math.abs(sx - n.x) < 58 && Math.abs(sy - n.y) < 38)
    if (hit) {
      onSelectNode(hit.id)
    }
  }

  function handleCanvasKeyDown(e: React.KeyboardEvent<HTMLCanvasElement>) {
    const idx = DEMO_NODE_META.findIndex((n) => n.id === selectedNodeId)
    if (e.key === "ArrowRight" || e.key === "ArrowDown") {
      e.preventDefault()
      const next = DEMO_NODE_META[(idx + 1) % DEMO_NODE_META.length]
      if (next) onSelectNode(next.id)
    } else if (e.key === "ArrowLeft" || e.key === "ArrowUp") {
      e.preventDefault()
      const prev = DEMO_NODE_META[(idx - 1 + DEMO_NODE_META.length) % DEMO_NODE_META.length]
      if (prev) onSelectNode(prev.id)
    }
  }

  return (
    <section className="border-b2-line bg-card flex min-w-0 flex-col overflow-hidden rounded-xl border">
      <div className="border-b2-line-2 flex flex-wrap items-center justify-between gap-2 border-b px-4 py-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-b2-ink font-semibold">
            供应链模拟工厂（点击工位查看角色与调参）
          </span>
          <span className="text-b2-muted hidden sm:inline">
            货箱流动 = 真实单据推进 · 橙圈 = 积压 ≥ 10 · 红圈 = 报错
          </span>
        </div>
        <div className="text-b2-muted flex items-center gap-3">
          <span className="inline-flex items-center gap-1">
            <span className="size-2.5 rounded-full bg-emerald-500" />
            正常
          </span>
          <span className="inline-flex items-center gap-1">
            <span className="size-2.5 rounded-full bg-amber-500" />
            积压
          </span>
          <span className="inline-flex items-center gap-1">
            <span className="size-2.5 rounded-full bg-rose-500" />
            报错
          </span>
        </div>
      </div>

      <div ref={wrapRef} className="relative w-full overflow-x-auto">
        <canvas
          ref={canvasRef}
          tabIndex={0}
          onClick={handleCanvasClick}
          onKeyDown={handleCanvasKeyDown}
          className="block w-full cursor-pointer"
          aria-label="供应链模拟工厂画布"
        />
      </div>

      <div className="border-b2-line-2 bg-b2-paper flex min-w-0 items-center gap-2 border-t px-4 py-2 text-xs">
        <span className="text-b2-muted shrink-0 font-mono">LIVE</span>
        <div className="text-b2-ink truncate font-mono">{liveTicker}</div>
      </div>
    </section>
  )
}
