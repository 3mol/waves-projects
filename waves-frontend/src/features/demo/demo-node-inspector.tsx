import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { DEMO_NODE_MAP } from "@/features/demo/demo-factory-canvas"
import type {
  ActionLogEntry,
  MockSyncStatus,
  RoleConfig,
  RoleRuntimeStats,
} from "@/lib/schemas/demo"
import { cn } from "@/lib/utils"
import { useEffect, useMemo, useRef, useState } from "react"

function Field({
  id,
  label,
  value,
  onChange,
  disabled,
}: {
  id: string
  label: string
  value: string
  onChange: (value: string) => void
  disabled: boolean
}) {
  return (
    <div className="space-y-1 text-xs">
      <label htmlFor={id} className="text-muted-foreground block">
        {label}
      </label>
      <Input id={id} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled} />
    </div>
  )
}

function formatClockMs(iso: string, offsetMs = 0): string {
  const ts = Date.parse(iso)
  if (!Number.isFinite(ts)) return "-"
  const d = new Date(ts - offsetMs)
  const hh = String(d.getHours()).padStart(2, "0")
  const mm = String(d.getMinutes()).padStart(2, "0")
  const ss = String(d.getSeconds()).padStart(2, "0")
  const mmm = String(d.getMilliseconds()).padStart(3, "0")
  return `${hh}:${mm}:${ss}.${mmm}`
}

function isFailed(result: string): boolean {
  return result !== "SUCCESS" && result !== "SKIPPED" && result !== "INJECTED"
}

export function DemoNodeInspector({
  selectedNodeId,
  configVersion,
  roleCfg,
  roleStats,
  roleActions,
  mockSync,
  canOperate,
  onSaveRole,
  onSaveMockSync,
  onOpenFullGantt,
  onSelectDoc,
}: {
  selectedNodeId: string
  configVersion: number
  roleCfg?: RoleConfig
  roleStats?: RoleRuntimeStats
  roleActions: ActionLogEntry[]
  mockSync: MockSyncStatus | null
  canOperate: boolean
  onSaveRole: (patch: Partial<RoleConfig>) => void
  onSaveMockSync: (payload: {
    intervalMs: number
    batchSize: number
    priceMin: number
    priceMax: number
    qtyMin: number
    qtyMax: number
  }) => void
  onOpenFullGantt: (role: string, onlyFailed?: boolean) => void
  onSelectDoc: (docCode: string) => void
}) {
  const node = DEMO_NODE_MAP[selectedNodeId]

  if (selectedNodeId === "mock_sync") {
    return (
      <MockSyncInspector
        nodeName={node?.name ?? "Mock 下单器"}
        icon={node?.icon ?? "⚡"}
        mockSync={mockSync}
        canOperate={canOperate}
        onSave={onSaveMockSync}
      />
    )
  }

  if (!roleCfg) {
    return (
      <aside className="border-b2-line bg-card rounded-xl border p-4 text-xs text-muted-foreground">
        请选择画布中的工位查看角色状态与参数。
      </aside>
    )
  }

  return (
    <RoleInspector
      icon={node?.icon ?? "👤"}
      zoneName={node?.zoneName ?? "作业区"}
      configVersion={configVersion}
      roleCfg={roleCfg}
      stats={roleStats}
      actions={roleActions}
      canOperate={canOperate}
      onSave={onSaveRole}
      onOpenFullGantt={(onlyFailed) => onOpenFullGantt(roleCfg.role, onlyFailed)}
      onSelectDoc={onSelectDoc}
    />
  )
}

function MockSyncInspector({
  nodeName,
  icon,
  mockSync,
  canOperate,
  onSave,
}: {
  nodeName: string
  icon: string
  mockSync: MockSyncStatus | null
  canOperate: boolean
  onSave: (payload: {
    intervalMs: number
    batchSize: number
    priceMin: number
    priceMax: number
    qtyMin: number
    qtyMax: number
  }) => void
}) {
  const [intervalMs, setIntervalMs] = useState(String(mockSync?.config.intervalMs ?? 5000))
  const [batchSize, setBatchSize] = useState(String(mockSync?.config.batchSize ?? 1))
  const [priceMin, setPriceMin] = useState(String(mockSync?.config.priceMin ?? 10))
  const [priceMax, setPriceMax] = useState(String(mockSync?.config.priceMax ?? 1000))
  const [qtyMin, setQtyMin] = useState(String(mockSync?.config.qtyMin ?? 1))
  const [qtyMax, setQtyMax] = useState(String(mockSync?.config.qtyMax ?? 5))

  const lastConfigSigRef = useRef<string>("")

  useEffect(() => {
    if (!mockSync) return
    const sig = JSON.stringify(mockSync.config)
    if (sig === lastConfigSigRef.current) return
    lastConfigSigRef.current = sig
    setIntervalMs(String(mockSync.config.intervalMs))
    setBatchSize(String(mockSync.config.batchSize))
    setPriceMin(String(mockSync.config.priceMin))
    setPriceMax(String(mockSync.config.priceMax))
    setQtyMin(String(mockSync.config.qtyMin))
    setQtyMax(String(mockSync.config.qtyMax))
  }, [mockSync])

  const isDirty = Boolean(
    mockSync &&
      (intervalMs !== String(mockSync.config.intervalMs) ||
        batchSize !== String(mockSync.config.batchSize) ||
        priceMin !== String(mockSync.config.priceMin) ||
        priceMax !== String(mockSync.config.priceMax) ||
        qtyMin !== String(mockSync.config.qtyMin) ||
        qtyMax !== String(mockSync.config.qtyMax)),
  )

  function handleResetSync() {
    if (!mockSync) return
    setIntervalMs(String(mockSync.config.intervalMs))
    setBatchSize(String(mockSync.config.batchSize))
    setPriceMin(String(mockSync.config.priceMin))
    setPriceMax(String(mockSync.config.priceMax))
    setQtyMin(String(mockSync.config.qtyMin))
    setQtyMax(String(mockSync.config.qtyMax))
  }

  return (
    <aside className="border-b2-line bg-card min-w-0 space-y-4 rounded-xl border p-4">
      <div className="border-b2-line-2 flex items-start justify-between gap-2 border-b pb-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="border-b2-line bg-b2-paper flex size-10 shrink-0 items-center justify-center rounded-xl border text-xl">
            {icon}
          </div>
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <h2 className="truncate text-sm font-semibold">{nodeName}</h2>
              <Badge variant="secondary" className="text-[10px]">
                订单入口
              </Badge>
            </div>
            <div className="text-muted-foreground truncate font-mono text-xs">waves-order-sync</div>
          </div>
        </div>
        <Badge variant={mockSync?.running ? "default" : "secondary"}>
          {mockSync?.running ? "运行中" : "已暂停"}
        </Badge>
      </div>

      {!mockSync ? (
        <div className="text-muted-foreground py-4 text-center text-xs">暂未获取到同步器状态。</div>
      ) : (
        <>
          <div className="grid grid-cols-3 gap-2 text-center">
            <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
              <div className="text-muted-foreground text-xs">已拉取</div>
              <div className="mt-0.5 font-mono text-sm font-semibold">
                {mockSync.stats?.pulled ?? 0}
              </div>
            </div>
            <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
              <div className="text-muted-foreground text-xs">已发布</div>
              <div className="mt-0.5 font-mono text-sm font-semibold">
                {mockSync.stats?.published ?? 0}
              </div>
            </div>
            <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
              <div className="text-muted-foreground text-xs">失败</div>
              <div className="mt-0.5 font-mono text-sm font-semibold">
                {mockSync.stats?.failed ?? 0}
              </div>
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="text-xs font-semibold">同步器调优参数</span>
                {isDirty && (
                  <Badge variant="secondary" className="bg-amber-100 text-[10px] text-amber-800">
                    未保存
                  </Badge>
                )}
              </div>
              {canOperate && (
                <div className="flex items-center gap-1.5">
                  {isDirty && (
                    <Button
                      size="sm"
                      variant="ghost"
                      className="h-7 px-2 text-xs"
                      onClick={handleResetSync}
                    >
                      重置
                    </Button>
                  )}
                  <Button
                    size="sm"
                    className="h-7 px-3 text-xs"
                    variant={isDirty ? "default" : "outline"}
                    disabled={!isDirty}
                    onClick={() =>
                      onSave({
                        intervalMs: Number(intervalMs),
                        batchSize: Number(batchSize),
                        priceMin: Number(priceMin),
                        priceMax: Number(priceMax),
                        qtyMin: Number(qtyMin),
                        qtyMax: Number(qtyMax),
                      })
                    }
                  >
                    保存配置
                  </Button>
                </div>
              )}
            </div>
            <div className="grid grid-cols-2 gap-2">
              <Field
                id="sync-interval"
                label="间隔 (ms)"
                value={intervalMs}
                onChange={setIntervalMs}
                disabled={!canOperate}
              />
              <Field
                id="sync-batch"
                label="每轮单数"
                value={batchSize}
                onChange={setBatchSize}
                disabled={!canOperate}
              />
              <Field
                id="sync-price-min"
                label="最低价"
                value={priceMin}
                onChange={setPriceMin}
                disabled={!canOperate}
              />
              <Field
                id="sync-price-max"
                label="最高价"
                value={priceMax}
                onChange={setPriceMax}
                disabled={!canOperate}
              />
              <Field
                id="sync-qty-min"
                label="最小数量"
                value={qtyMin}
                onChange={setQtyMin}
                disabled={!canOperate}
              />
              <Field
                id="sync-qty-max"
                label="最大数量"
                value={qtyMax}
                onChange={setQtyMax}
                disabled={!canOperate}
              />
            </div>
          </div>
        </>
      )}
    </aside>
  )
}

function RoleInspector({
  icon,
  zoneName,
  configVersion,
  roleCfg,
  stats,
  actions,
  canOperate,
  onSave,
  onOpenFullGantt,
  onSelectDoc,
}: {
  icon: string
  zoneName: string
  configVersion: number
  roleCfg: RoleConfig
  stats?: RoleRuntimeStats
  actions: ActionLogEntry[]
  canOperate: boolean
  onSave: (patch: Partial<RoleConfig>) => void
  onOpenFullGantt: (onlyFailed?: boolean) => void
  onSelectDoc: (docCode: string) => void
}) {
  const [capacity, setCapacity] = useState(String(roleCfg.capacity))
  const [pollIntervalMs, setPollIntervalMs] = useState(String(roleCfg.pollIntervalMs))
  const [p50Ms, setP50Ms] = useState(String(roleCfg.thinkTime.p50Ms))
  const [p95Ms, setP95Ms] = useState(String(roleCfg.thinkTime.p95Ms))
  const [errorRate, setErrorRate] = useState(String(roleCfg.errorRate))
  const [cancelRate, setCancelRate] = useState(String(roleCfg.cancelRate))
  const [dupRate, setDupRate] = useState(String(roleCfg.duplicateSubmitRate))
  const lastSyncKeyRef = useRef<string>(`${roleCfg.role}:${configVersion}`)

  useEffect(() => {
    const syncKey = `${roleCfg.role}:${configVersion}`
    if (syncKey === lastSyncKeyRef.current) return
    lastSyncKeyRef.current = syncKey
    setCapacity(String(roleCfg.capacity))
    setPollIntervalMs(String(roleCfg.pollIntervalMs))
    setP50Ms(String(roleCfg.thinkTime.p50Ms))
    setP95Ms(String(roleCfg.thinkTime.p95Ms))
    setErrorRate(String(roleCfg.errorRate))
    setCancelRate(String(roleCfg.cancelRate))
    setDupRate(String(roleCfg.duplicateSubmitRate))
  }, [roleCfg, configVersion])

  const isDirty =
    capacity !== String(roleCfg.capacity) ||
    pollIntervalMs !== String(roleCfg.pollIntervalMs) ||
    p50Ms !== String(roleCfg.thinkTime.p50Ms) ||
    p95Ms !== String(roleCfg.thinkTime.p95Ms) ||
    errorRate !== String(roleCfg.errorRate) ||
    cancelRate !== String(roleCfg.cancelRate) ||
    dupRate !== String(roleCfg.duplicateSubmitRate)

  function handleResetRole() {
    setCapacity(String(roleCfg.capacity))
    setPollIntervalMs(String(roleCfg.pollIntervalMs))
    setP50Ms(String(roleCfg.thinkTime.p50Ms))
    setP95Ms(String(roleCfg.thinkTime.p95Ms))
    setErrorRate(String(roleCfg.errorRate))
    setCancelRate(String(roleCfg.cancelRate))
    setDupRate(String(roleCfg.duplicateSubmitRate))
  }

  const miniActions = useMemo(() => actions.slice(0, 6), [actions])
  const maxDur = useMemo(
    () => Math.max(400, ...miniActions.map((a) => Math.max(0, a.thinkMs) + Math.max(0, a.apiMs))),
    [miniActions],
  )

  const backlog = stats?.backlog ?? 0
  const failed = stats?.failed ?? 0
  const completed = stats?.completed ?? 0
  const statusLabel = !roleCfg.enabled
    ? "已停用"
    : failed > 0 && completed === 0
      ? "报错告警"
      : backlog >= 10
        ? "瓶颈积压"
        : "运行健康"
  const statusVariant: "default" | "secondary" | "destructive" = !roleCfg.enabled
    ? "secondary"
    : failed > 0 && completed === 0
      ? "destructive"
      : "default"

  return (
    <aside className="border-b2-line bg-card min-w-0 space-y-4 rounded-xl border p-4">
      <div className="border-b2-line-2 flex items-start justify-between gap-2 border-b pb-3">
        <div className="flex min-w-0 items-center gap-3">
          <div className="border-b2-line bg-b2-paper flex size-10 shrink-0 items-center justify-center rounded-xl border text-xl">
            {icon}
          </div>
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-1.5">
              <h2 className="truncate text-sm font-semibold">{roleCfg.displayName}</h2>
              <Badge variant="secondary" className="text-[10px]">
                {zoneName}
              </Badge>
            </div>
            <div className="text-muted-foreground truncate font-mono text-xs">
              {roleCfg.role} · {roleCfg.actor}
            </div>
          </div>
        </div>
        <div className="flex shrink-0 flex-col items-end gap-1">
          <Badge variant={statusVariant}>{statusLabel}</Badge>
          {canOperate && (
            <button
              type="button"
              className="text-muted-foreground hover:text-foreground text-[11px] hover:underline"
              onClick={() => onSave({ enabled: !roleCfg.enabled })}
            >
              {roleCfg.enabled ? "停用" : "启用"}
            </button>
          )}
        </div>
      </div>

      {/* KPI Tiles */}
      <div className="grid grid-cols-3 gap-2 text-center">
        <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
          <div className="text-muted-foreground text-xs">完成</div>
          <div className="mt-0.5 font-mono text-sm font-semibold">{completed}</div>
        </div>
        <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
          <div className="text-muted-foreground text-xs">积压</div>
          <div
            className={cn(
              "mt-0.5 font-mono text-sm font-semibold",
              backlog >= 10 && "text-amber-600",
            )}
          >
            {backlog}
          </div>
        </div>
        <div className="border-b2-line-2 bg-b2-paper rounded-lg border p-2">
          <div className="text-muted-foreground text-xs">成功率</div>
          <div
            className={cn(
              "mt-0.5 font-mono text-sm font-semibold",
              failed > 0 && completed === 0 && "text-rose-600",
            )}
          >
            {((stats?.successRate ?? 1) * 100).toFixed(1)}%
          </div>
        </div>
      </div>

      <div className="text-muted-foreground flex flex-wrap justify-between gap-2 font-mono text-[11px]">
        <span>
          在岗 {stats?.activeWorkers ?? 0}/{roleCfg.capacity}
        </span>
        <span>失败 {failed}</span>
        <span>
          think {Math.round(stats?.avgThinkMs ?? 0)}ms · api {Math.round(stats?.avgApiMs ?? 0)}ms
        </span>
      </div>

      {/* Role Config Form */}
      <div className="space-y-2 pt-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="text-xs font-semibold">角色调优参数</span>
            {isDirty && (
              <Badge variant="secondary" className="bg-amber-100 text-[10px] text-amber-800">
                未保存
              </Badge>
            )}
          </div>
          {canOperate && (
            <div className="flex items-center gap-1.5">
              {isDirty && (
                <Button
                  size="sm"
                  variant="ghost"
                  className="h-7 px-2 text-xs"
                  onClick={handleResetRole}
                >
                  重置
                </Button>
              )}
              <Button
                size="sm"
                className="h-7 px-3 text-xs"
                variant={isDirty ? "default" : "outline"}
                disabled={!isDirty}
                onClick={() =>
                  onSave({
                    capacity: Number(capacity),
                    pollIntervalMs: Number(pollIntervalMs),
                    thinkTime: {
                      ...roleCfg.thinkTime,
                      p50Ms: Number(p50Ms),
                      p95Ms: Number(p95Ms),
                    },
                    errorRate: Number(errorRate),
                    cancelRate: Number(cancelRate),
                    duplicateSubmitRate: Number(dupRate),
                  })
                }
              >
                保存配置
              </Button>
            </div>
          )}
        </div>
        <div className="grid grid-cols-2 gap-2">
          <Field
            id={`${roleCfg.role}-capacity`}
            label="并发人手"
            value={capacity}
            onChange={setCapacity}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-poll`}
            label="轮询 (ms)"
            value={pollIntervalMs}
            onChange={setPollIntervalMs}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-p50`}
            label="p50 耗时 (ms)"
            value={p50Ms}
            onChange={setP50Ms}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-p95`}
            label="p95 耗时 (ms)"
            value={p95Ms}
            onChange={setP95Ms}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-error-rate`}
            label="异常率 (0~1)"
            value={errorRate}
            onChange={setErrorRate}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-cancel-rate`}
            label="取消率 (0~1)"
            value={cancelRate}
            onChange={setCancelRate}
            disabled={!canOperate}
          />
          <Field
            id={`${roleCfg.role}-dup-rate`}
            label="重复提交率 (0~1)"
            value={dupRate}
            onChange={setDupRate}
            disabled={!canOperate}
          />
        </div>
      </div>

      {/* Live Mini-Gantt */}
      <div className="border-b2-line-2 space-y-2 border-t pt-3">
        <div className="flex items-center justify-between gap-2 text-xs">
          <span className="font-semibold">实时甘特图流水</span>
          <Button
            size="sm"
            variant="ghost"
            className="h-6 px-2 text-xs"
            onClick={() => onOpenFullGantt(false)}
          >
            甘特图流水 →
          </Button>
        </div>

        {miniActions.length === 0 ? (
          <div className="text-muted-foreground rounded-lg border border-dashed py-4 text-center text-xs">
            暂无动作记录
          </div>
        ) : (
          <div className="space-y-1.5">
            {miniActions.map((act, idx) => {
              const dur = Math.max(0, act.thinkMs) + Math.max(0, act.apiMs)
              const thinkPct = Math.max(3, (Math.max(0, act.thinkMs) / maxDur) * 100)
              const apiPct = Math.max(4, (Math.max(0, act.apiMs) / maxDur) * 100)
              const err = isFailed(act.result)
              return (
                <div
                  key={`${act.docCode}-${act.timestamp}-${idx}`}
                  className="bg-b2-paper border-b2-line-2 space-y-1 rounded-lg border p-2 text-xs"
                >
                  <div className="flex items-center justify-between gap-2 font-mono text-[11px]">
                    <span className="text-muted-foreground shrink-0">
                      {formatClockMs(act.timestamp, dur)}
                    </span>
                    <button
                      type="button"
                      className="truncate text-blue-600 hover:underline"
                      onClick={() => onSelectDoc(act.docCode)}
                    >
                      {act.docCode}
                    </button>
                    <span className="text-muted-foreground shrink-0">{dur}ms</span>
                  </div>
                  <div className="bg-card flex h-2 w-full overflow-hidden rounded">
                    {act.thinkMs > 0 && (
                      <div className="h-full bg-slate-300" style={{ width: `${thinkPct}%` }} />
                    )}
                    <div
                      className={cn(
                        "h-full",
                        act.result === "SUCCESS"
                          ? "bg-emerald-500"
                          : act.result === "INJECTED"
                            ? "bg-amber-500"
                            : "bg-rose-500",
                      )}
                      style={{ width: `${apiPct}%` }}
                    />
                  </div>
                  {err && (
                    <div className="line-clamp-2 font-mono text-[11px] break-all text-rose-700">
                      [{act.errorCode ?? "HTTP"}] {act.errorMsg ?? "执行失败"}
                    </div>
                  )}
                </div>
              )
            })}
          </div>
        )}
      </div>
    </aside>
  )
}
