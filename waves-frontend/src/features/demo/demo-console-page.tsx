import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { B2PageHeader } from "@/features/common/b2"
import {
  applyDemoScenario,
  getDemoConfig,
  getDemoStatus,
  getMockSyncStatus,
  listDemoRoles,
  listDemoScenarios,
  patchDemoGlobal,
  patchDemoRole,
  patchMockSync,
  pauseDemo,
  startDemo,
} from "@/lib/api/demo"
import { hasPermission, useAuth } from "@/lib/auth/auth-store"
import type {
  DemoConfig,
  DemoStatus,
  MockSyncStatus,
  RoleConfig,
  RoleRuntimeStats,
  ScenarioSummary,
} from "@/lib/schemas/demo"
import { PauseIcon, PlayIcon, RefreshCwIcon, TerminalIcon } from "lucide-react"
import { useCallback, useEffect, useState } from "react"
import { toast } from "sonner"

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

export function DemoConsolePage() {
  const { user } = useAuth()
  const canOperate = hasPermission("demo:operate", user)

  const [status, setStatus] = useState<DemoStatus | null>(null)
  const [config, setConfig] = useState<DemoConfig | null>(null)
  const [roles, setRoles] = useState<RoleRuntimeStats[]>([])
  const [scenarios, setScenarios] = useState<ScenarioSummary[]>([])
  const [mockSync, setMockSync] = useState<MockSyncStatus | null>(null)
  const [loading, setLoading] = useState(true)
  const [timeScaleInput, setTimeScaleInput] = useState("1")
  const [syncIntervalInput, setSyncIntervalInput] = useState("5000")
  const [syncBatchInput, setSyncBatchInput] = useState("1")
  const [syncPriceMinInput, setSyncPriceMinInput] = useState("10")
  const [syncPriceMaxInput, setSyncPriceMaxInput] = useState("1000")
  const [syncQtyMinInput, setSyncQtyMinInput] = useState("1")
  const [syncQtyMaxInput, setSyncQtyMaxInput] = useState("5")

  const loadAll = useCallback(async (syncForms = false) => {
    try {
      const [s, c, r, sc, ms] = await Promise.all([
        getDemoStatus(),
        getDemoConfig(),
        listDemoRoles(),
        listDemoScenarios(),
        getMockSyncStatus().catch(() => null),
      ])
      setStatus(s)
      setConfig(c)
      setRoles(r)
      setScenarios(sc)
      setMockSync(ms)
      if (syncForms) {
        setTimeScaleInput(String(c.global.timeScale))
        if (ms) {
          setSyncIntervalInput(String(ms.config.intervalMs))
          setSyncBatchInput(String(ms.config.batchSize))
          setSyncPriceMinInput(String(ms.config.priceMin))
          setSyncPriceMaxInput(String(ms.config.priceMax))
          setSyncQtyMinInput(String(ms.config.qtyMin))
          setSyncQtyMaxInput(String(ms.config.qtyMax))
        }
      }
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "加载演示控制台数据失败")
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void loadAll(true)
    const timer = window.setInterval(() => {
      void loadAll(false)
    }, 3000)
    return () => window.clearInterval(timer)
  }, [loadAll])

  async function handleToggleRun() {
    if (!status) return
    try {
      const next = status.state === "RUNNING" ? await pauseDemo() : await startDemo()
      setStatus(next)
      toast.success(next.state === "RUNNING" ? "演示引擎已启动" : "演示引擎已暂停")
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "切换状态失败")
    }
  }

  async function handleSaveTimeScale() {
    if (!config) return
    const val = Number(timeScaleInput)
    if (!Number.isFinite(val) || val <= 0) {
      toast.error("timeScale 必须大于 0")
      return
    }
    try {
      const next = await patchDemoGlobal(config.version, val)
      setConfig(next)
      toast.success("全局倍速已更新")
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "更新全局倍速失败")
    }
  }

  async function handleApplyScenario(name: string) {
    try {
      const next = await applyDemoScenario(name)
      setConfig(next)
      setTimeScaleInput(String(next.global.timeScale))
      toast.success(`已切换场景：${name}`)
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "切换场景失败")
    }
  }

  async function handleSaveMockSync() {
    try {
      const next = await patchMockSync({
        intervalMs: Number(syncIntervalInput),
        batchSize: Number(syncBatchInput),
        priceMin: Number(syncPriceMinInput),
        priceMax: Number(syncPriceMaxInput),
        qtyMin: Number(syncQtyMinInput),
        qtyMax: Number(syncQtyMaxInput),
      })
      setMockSync(next)
      toast.success("同步器参数已更新（下一轮生效）")
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "更新同步器参数失败")
    }
  }

  async function handleSaveRole(roleCfg: RoleConfig, patch: Partial<RoleConfig>) {
    if (!config) return
    try {
      const next = await patchDemoRole(roleCfg.role, {
        version: config.version,
        enabled: patch.enabled ?? roleCfg.enabled,
        capacity: patch.capacity ?? roleCfg.capacity,
        pollIntervalMs: patch.pollIntervalMs ?? roleCfg.pollIntervalMs,
        thinkTime: patch.thinkTime ?? roleCfg.thinkTime,
        errorRate: patch.errorRate ?? roleCfg.errorRate,
        cancelRate: patch.cancelRate ?? roleCfg.cancelRate,
        claimEnabled: patch.claimEnabled ?? roleCfg.claimEnabled,
      })
      setConfig(next)
      toast.success(`已更新角色：${roleCfg.displayName}`)
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : `更新角色 ${roleCfg.displayName} 失败`)
    }
  }

  if (loading) {
    return <div className="p-6 text-sm text-muted-foreground">正在加载演示控制台...</div>
  }

  return (
    <div className="space-y-6">
      <B2PageHeader
        title="演示控制台"
        actions={
          <>
            <Button variant="outline" size="sm" onClick={() => void loadAll(true)}>
              <RefreshCwIcon className="mr-1.5 size-4" />
              刷新
            </Button>
            {canOperate && status && (
              <Button size="sm" onClick={() => void handleToggleRun()}>
                {status.state === "RUNNING" ? (
                  <>
                    <PauseIcon className="mr-1.5 size-4" />
                    暂停
                  </>
                ) : (
                  <>
                    <PlayIcon className="mr-1.5 size-4" />
                    启动
                  </>
                )}
              </Button>
            )}
          </>
        }
      />

      {status && config && (
        <div className="border-b2-line bg-card rounded-xl border p-4">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="flex flex-wrap items-center gap-3 text-sm">
              <Badge variant={status.state === "RUNNING" ? "default" : "secondary"}>
                {status.state}
              </Badge>
              <span>运行批次：{status.runId}</span>
              <span>当前场景：{status.scenario}</span>
              <span>已运行：{status.uptimeSeconds}s</span>
              <span>配置版本：v{config.version}</span>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <span className="text-muted-foreground text-xs">timeScale</span>
              <Input
                className="h-8 w-20"
                value={timeScaleInput}
                onChange={(e) => setTimeScaleInput(e.target.value)}
                disabled={!canOperate}
              />
              {canOperate && (
                <Button variant="outline" size="sm" onClick={() => void handleSaveTimeScale()}>
                  应用
                </Button>
              )}
            </div>
          </div>

          <div className="mt-3 flex flex-wrap items-center justify-between gap-3 border-t pt-3">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-muted-foreground text-xs">预置场景：</span>
              {scenarios.map((s) => (
                <Button
                  key={s.name}
                  variant={s.active ? "default" : "outline"}
                  size="sm"
                  disabled={!canOperate}
                  title={s.description}
                  onClick={() => void handleApplyScenario(s.name)}
                >
                  {s.name}
                </Button>
              ))}
            </div>
            <div className="text-muted-foreground flex items-center gap-1.5 font-mono text-xs">
              <TerminalIcon className="size-3.5" />
              硬重置：{status.resetCommand}
            </div>
          </div>
        </div>
      )}

      {mockSync && (
        <div className="border-b2-line bg-card rounded-xl border p-4">
          <div className="mb-3 flex items-center justify-between">
            <div className="flex items-center gap-2">
              <h2 className="font-semibold">Mock 下单同步器（waves-order-sync）</h2>
              <Badge variant={mockSync.running ? "default" : "secondary"}>
                {mockSync.running ? "运行中" : "已暂停"}
              </Badge>
            </div>
            {mockSync.stats && (
              <div className="text-muted-foreground text-xs">
                最近一轮：拉取 {mockSync.stats.pulled} / 发布 {mockSync.stats.published} / 失败{" "}
                {mockSync.stats.failed}
              </div>
            )}
          </div>
          <div className="grid grid-cols-2 gap-3 md:grid-cols-6">
            <Field
              id="sync-interval"
              label="间隔 (ms)"
              value={syncIntervalInput}
              onChange={setSyncIntervalInput}
              disabled={!canOperate}
            />
            <Field
              id="sync-batch"
              label="每批单数"
              value={syncBatchInput}
              onChange={setSyncBatchInput}
              disabled={!canOperate}
            />
            <Field
              id="sync-price-min"
              label="最低价"
              value={syncPriceMinInput}
              onChange={setSyncPriceMinInput}
              disabled={!canOperate}
            />
            <Field
              id="sync-price-max"
              label="最高价"
              value={syncPriceMaxInput}
              onChange={setSyncPriceMaxInput}
              disabled={!canOperate}
            />
            <Field
              id="sync-qty-min"
              label="最小数量"
              value={syncQtyMinInput}
              onChange={setSyncQtyMinInput}
              disabled={!canOperate}
            />
            <Field
              id="sync-qty-max"
              label="最大数量"
              value={syncQtyMaxInput}
              onChange={setSyncQtyMaxInput}
              disabled={!canOperate}
            />
          </div>
          {canOperate && (
            <div className="mt-3 flex justify-end">
              <Button size="sm" variant="outline" onClick={() => void handleSaveMockSync()}>
                保存同步器参数
              </Button>
            </div>
          )}
        </div>
      )}

      <div className="grid gap-4 md:grid-cols-2">
        {config?.roles.map((roleCfg) => {
          const stats = roles.find((r) => r.role === roleCfg.role)
          return (
            <RoleCard
              key={roleCfg.role}
              roleCfg={roleCfg}
              stats={stats}
              canOperate={canOperate}
              onSave={(patch) => void handleSaveRole(roleCfg, patch)}
            />
          )
        })}
      </div>
    </div>
  )
}

function RoleCard({
  roleCfg,
  stats,
  canOperate,
  onSave,
}: {
  roleCfg: RoleConfig
  stats?: RoleRuntimeStats
  canOperate: boolean
  onSave: (patch: Partial<RoleConfig>) => void
}) {
  const [capacity, setCapacity] = useState(String(roleCfg.capacity))
  const [pollIntervalMs, setPollIntervalMs] = useState(String(roleCfg.pollIntervalMs))
  const [p50Ms, setP50Ms] = useState(String(roleCfg.thinkTime.p50Ms))
  const [p95Ms, setP95Ms] = useState(String(roleCfg.thinkTime.p95Ms))
  const [errorRate, setErrorRate] = useState(String(roleCfg.errorRate))
  const [cancelRate, setCancelRate] = useState(String(roleCfg.cancelRate))

  useEffect(() => {
    setCapacity(String(roleCfg.capacity))
    setPollIntervalMs(String(roleCfg.pollIntervalMs))
    setP50Ms(String(roleCfg.thinkTime.p50Ms))
    setP95Ms(String(roleCfg.thinkTime.p95Ms))
    setErrorRate(String(roleCfg.errorRate))
    setCancelRate(String(roleCfg.cancelRate))
  }, [roleCfg])

  return (
    <div className="border-b2-line bg-card rounded-xl border p-4">
      <div className="mb-3 flex items-center justify-between">
        <div>
          <div className="flex items-center gap-2">
            <h3 className="font-semibold">{roleCfg.displayName}</h3>
            <span className="text-muted-foreground font-mono text-xs">{roleCfg.role}</span>
            <Badge variant={roleCfg.enabled ? "default" : "secondary"}>
              {roleCfg.enabled ? "启用" : "停用"}
            </Badge>
          </div>
          <div className="text-muted-foreground mt-1 text-xs">
            在岗 {stats?.activeWorkers ?? 0}/{roleCfg.capacity} · 积压 {stats?.backlog ?? 0} · 完成{" "}
            {stats?.completed ?? 0} · 失败 {stats?.failed ?? 0} · 成功率{" "}
            {((stats?.successRate ?? 1) * 100).toFixed(1)}%
          </div>
        </div>
        {canOperate && (
          <Button size="sm" variant="outline" onClick={() => onSave({ enabled: !roleCfg.enabled })}>
            {roleCfg.enabled ? "停用" : "启用"}
          </Button>
        )}
      </div>

      <div className="grid grid-cols-3 gap-2">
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
          id={`${roleCfg.role}-error-rate`}
          label="异常率 (0~1)"
          value={errorRate}
          onChange={setErrorRate}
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
          id={`${roleCfg.role}-cancel-rate`}
          label="取消率 (0~1)"
          value={cancelRate}
          onChange={setCancelRate}
          disabled={!canOperate}
        />
      </div>

      {canOperate && (
        <div className="mt-3 flex justify-end">
          <Button
            size="sm"
            variant="outline"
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
              })
            }
          >
            保存角色参数
          </Button>
        </div>
      )}
    </div>
  )
}
