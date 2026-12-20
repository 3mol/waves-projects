import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { B2PageHeader } from "@/features/common/b2"
import { DEMO_NODE_MAP, DemoFactoryCanvas } from "@/features/demo/demo-factory-canvas"
import { DemoGanttDialog } from "@/features/demo/demo-gantt-dialog"
import { DemoNodeInspector } from "@/features/demo/demo-node-inspector"
import {
  applyDemoScenario,
  deleteDemoScenario,
  exportDemoScenarioYaml,
  getDemoConfig,
  getDemoReport,
  getDemoStatus,
  getDocumentTimeline,
  getMockSyncStatus,
  importDemoScenarioYaml,
  listDemoRoles,
  listDemoScenarios,
  listRoleActions,
  patchDemoGlobal,
  patchDemoRole,
  patchMockSync,
  pauseDemo,
  saveDemoScenario,
  startDemo,
} from "@/lib/api/demo"
import { hasPermission, useAuth } from "@/lib/auth/auth-store"
import type {
  ActionLogEntry,
  DemoConfig,
  DemoReport,
  DemoStatus,
  DocumentTimeline,
  MockSyncStatus,
  RoleConfig,
  RoleRuntimeStats,
  ScenarioSummary,
} from "@/lib/schemas/demo"
import { cn } from "@/lib/utils"
import {
  ChevronDownIcon,
  ChevronRightIcon,
  DownloadIcon,
  PauseIcon,
  PlayIcon,
  RefreshCwIcon,
  SaveIcon,
  TerminalIcon,
  Trash2Icon,
  UploadIcon,
} from "lucide-react"
import { useCallback, useEffect, useMemo, useRef, useState } from "react"
import { toast } from "sonner"

const SPEED_OPTIONS = [
  { label: "0.5x", timeScale: 2 },
  { label: "1x", timeScale: 1 },
  { label: "2x", timeScale: 0.5 },
  { label: "5x", timeScale: 0.2 },
]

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
  const [report, setReport] = useState<DemoReport | null>(null)
  const [selectedNodeId, setSelectedNodeId] = useState<string>("picker")
  const [inspectorActions, setInspectorActions] = useState<ActionLogEntry[]>([])
  const [healthExpanded, setHealthExpanded] = useState(false)

  const [ganttRole, setGanttRole] = useState<string | null>(null)
  const [ganttActions, setGanttActions] = useState<ActionLogEntry[]>([])
  const [selectedTimeline, setSelectedTimeline] = useState<DocumentTimeline | null>(null)
  const [ganttOpen, setGanttOpen] = useState(false)
  const [ganttMode, setGanttMode] = useState<"role" | "doc">("role")
  const [ganttOnlyFailed, setGanttOnlyFailed] = useState(false)

  const [saveDialogOpen, setSaveDialogOpen] = useState(false)
  const [saveScenarioName, setSaveScenarioName] = useState("")
  const [saveScenarioDesc, setSaveScenarioDesc] = useState("")
  const [importDialogOpen, setImportDialogOpen] = useState(false)
  const [importYamlText, setImportYamlText] = useState("")
  const [loading, setLoading] = useState(true)
  const [timeScaleInput, setTimeScaleInput] = useState("1")
  const pollInflightRef = useRef(false)
  const selectedNodeIdRef = useRef(selectedNodeId)
  selectedNodeIdRef.current = selectedNodeId

  const loadInspectorActions = useCallback(async (nodeId: string) => {
    if (nodeId === "mock_sync") {
      setInspectorActions([])
      return
    }
    try {
      const actions = await listRoleActions(nodeId, 12)
      setInspectorActions(Array.isArray(actions) ? actions : [])
    } catch {
      setInspectorActions([])
    }
  }, [])

  const loadLiveTelemetry = useCallback(async () => {
    if (pollInflightRef.current || document.hidden) return
    pollInflightRef.current = true
    try {
      const nodeId = selectedNodeIdRef.current
      const [s, r, ms, rp, actions] = await Promise.all([
        getDemoStatus(),
        listDemoRoles(),
        getMockSyncStatus().catch(() => null),
        getDemoReport().catch(() => null),
        nodeId === "mock_sync"
          ? Promise.resolve([] as ActionLogEntry[])
          : listRoleActions(nodeId, 12).catch(() => [] as ActionLogEntry[]),
      ])
      setStatus(s)
      setRoles(r)
      setMockSync(ms)
      setReport(rp)
      if (selectedNodeIdRef.current === nodeId) {
        setInspectorActions(Array.isArray(actions) ? actions : [])
      }
    } catch {
      // Keep UI responsive during transient polling hiccups
    } finally {
      pollInflightRef.current = false
    }
  }, [])

  const loadAll = useCallback(async (syncForms = false) => {
    try {
      const [s, c, r, sc, ms, rp] = await Promise.all([
        getDemoStatus(),
        getDemoConfig(),
        listDemoRoles(),
        listDemoScenarios(),
        getMockSyncStatus().catch(() => null),
        getDemoReport().catch(() => null),
      ])
      setStatus(s)
      setConfig(c)
      setRoles(r)
      setScenarios(sc)
      setMockSync(ms)
      setReport(rp)
      if (syncForms) {
        setTimeScaleInput(String(c.global.timeScale))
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
      void loadLiveTelemetry()
    }, 5000)
    const onVis = () => {
      if (!document.hidden) {
        void loadLiveTelemetry()
      }
    }
    document.addEventListener("visibilitychange", onVis)
    return () => {
      window.clearInterval(timer)
      document.removeEventListener("visibilitychange", onVis)
    }
  }, [loadAll, loadLiveTelemetry])

  useEffect(() => {
    void loadInspectorActions(selectedNodeId)
  }, [selectedNodeId, loadInspectorActions])

  const hasIssues = useMemo(() => {
    if (!report) return false
    return (
      report.dltOpenCount > 0 ||
      report.outboxDeadCount > 0 ||
      report.stuckDocuments.length > 0 ||
      report.invariantViolations.length > 0 ||
      report.errorSummary.length > 0
    )
  }, [report])

  useEffect(() => {
    if (hasIssues) {
      setHealthExpanded(true)
    }
  }, [hasIssues])

  const telemetry = useMemo(() => {
    let completed = 0
    let failed = 0
    let backlog = 0
    let activeWorkers = 0
    let capacity = 0
    for (const r of roles) {
      completed += r.completed
      failed += r.failed
      backlog += r.backlog
      activeWorkers += r.activeWorkers
      capacity += r.capacity
    }
    return { completed, failed, backlog, activeWorkers, capacity }
  }, [roles])

  const liveTicker = useMemo(() => {
    const latest = inspectorActions[0]
    if (latest) {
      const prefix = latest.result === "SUCCESS" ? "✓" : "⚠"
      const extra = latest.errorMsg
        ? ` · [${latest.errorCode ?? "HTTP"}] ${latest.errorMsg}`
        : ` · ${latest.thinkMs + latest.apiMs}ms`
      return `${prefix} ${DEMO_NODE_MAP[latest.role]?.name ?? latest.role} ${latest.action} ${latest.docCode}${extra}`
    }
    if (status) {
      return `批次 ${status.runId} · 场景 ${status.scenario} · 运行 ${status.uptimeSeconds}s · 点击任意工位查看实时流水与调参`
    }
    return "等待模拟工厂数据..."
  }, [inspectorActions, status])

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

  async function handleSaveTimeScale(overrideVal?: number) {
    if (!config) return
    const val = overrideVal ?? Number(timeScaleInput)
    if (!Number.isFinite(val) || val <= 0) {
      toast.error("timeScale 必须大于 0")
      return
    }
    try {
      const next = await patchDemoGlobal(config.version, val)
      setConfig(next)
      setTimeScaleInput(String(val))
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

  async function handleSaveMockSync(payload: {
    intervalMs: number
    batchSize: number
    priceMin: number
    priceMax: number
    qtyMin: number
    qtyMax: number
  }) {
    try {
      const next = await patchMockSync(payload)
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
        duplicateSubmitRate: patch.duplicateSubmitRate ?? roleCfg.duplicateSubmitRate,
        claimEnabled: patch.claimEnabled ?? roleCfg.claimEnabled,
      })
      setConfig(next)
      toast.success(`已更新角色：${roleCfg.displayName}`)
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : `更新角色 ${roleCfg.displayName} 失败`)
    }
  }

  async function handleOpenActions(role: string, onlyFailed = false) {
    setGanttRole(role)
    setGanttMode("role")
    setGanttOnlyFailed(onlyFailed)
    setGanttOpen(true)
    try {
      const actions = await listRoleActions(role, 50)
      setGanttActions(actions)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "加载角色流水失败")
      setGanttActions([])
    }
  }

  async function handleOpenTimeline(docCode: string, fromRole = false) {
    if (!fromRole) {
      setGanttRole(null)
    }
    try {
      const tl = await getDocumentTimeline(docCode)
      setSelectedTimeline(tl)
      setGanttMode("doc")
      setGanttOpen(true)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "加载单据时间线失败")
    }
  }

  async function handleSaveScenario() {
    try {
      await saveDemoScenario(saveScenarioName, saveScenarioDesc)
      toast.success(`已另存场景：${saveScenarioName}`)
      setSaveDialogOpen(false)
      setSaveScenarioName("")
      setSaveScenarioDesc("")
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "另存场景失败")
    }
  }

  async function handleDeleteScenario(name: string) {
    try {
      await deleteDemoScenario(name)
      toast.success(`已删除场景：${name}`)
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "删除场景失败")
    }
  }

  async function handleExportYaml() {
    try {
      const exported = await exportDemoScenarioYaml()
      const blob = new Blob([exported.yaml], { type: "application/x-yaml;charset=utf-8" })
      const url = URL.createObjectURL(blob)
      const a = document.createElement("a")
      a.href = url
      a.download = exported.fileName
      a.click()
      URL.revokeObjectURL(url)
      toast.success(`已导出 ${exported.fileName}`)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "导出 YAML 失败")
    }
  }

  async function handleImportYaml() {
    try {
      const next = await importDemoScenarioYaml(importYamlText, true)
      setConfig(next)
      setTimeScaleInput(String(next.global.timeScale))
      setImportDialogOpen(false)
      setImportYamlText("")
      toast.success(`已导入并应用场景：${next.scenario}`)
      void loadAll(false)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "导入 YAML 失败")
    }
  }

  if (loading) {
    return <div className="text-muted-foreground p-6 text-sm">正在加载演示控制台...</div>
  }

  const selectedRoleCfg = config?.roles.find((r) => r.role === selectedNodeId)
  const selectedRoleStats = roles.find((r) => r.role === selectedNodeId)

  return (
    <div className="space-y-4">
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
                    暂停工厂
                  </>
                ) : (
                  <>
                    <PlayIcon className="mr-1.5 size-4" />
                    启动工厂
                  </>
                )}
              </Button>
            )}
          </>
        }
      />

      {/* Top Game HUD */}
      {status && config && (
        <div className="border-b2-line bg-card space-y-3 rounded-xl border p-3.5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2.5 text-xs">
              <span
                className={cn(
                  "inline-block size-2.5 rounded-full",
                  status.state === "RUNNING" ? "bg-emerald-500" : "bg-amber-500",
                )}
              />
              <Badge variant={status.state === "RUNNING" ? "default" : "secondary"}>
                {status.state}
              </Badge>
              <span className="font-mono">运行批次：{status.runId}</span>
              <span className="text-muted-foreground">场景：{status.scenario}</span>
              <span className="text-muted-foreground">已运行：{status.uptimeSeconds}s</span>
              <span className="text-muted-foreground">v{config.version}</span>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <div className="border-b2-line bg-b2-paper inline-flex items-center rounded-lg border p-0.5">
                {SPEED_OPTIONS.map((opt) => {
                  const active = Math.abs(config.global.timeScale - opt.timeScale) < 0.01
                  return (
                    <button
                      key={opt.label}
                      type="button"
                      disabled={!canOperate}
                      onClick={() => void handleSaveTimeScale(opt.timeScale)}
                      className={cn(
                        "rounded px-2 py-1 font-mono text-xs transition",
                        active
                          ? "bg-card text-b2-accent font-semibold shadow-xs"
                          : "text-b2-muted hover:text-b2-ink",
                      )}
                    >
                      {opt.label}
                    </button>
                  )
                })}
              </div>
              <div className="flex items-center gap-1.5">
                <span className="text-muted-foreground text-xs">timeScale</span>
                <Input
                  className="h-7 w-16 font-mono text-xs"
                  value={timeScaleInput}
                  onChange={(e) => setTimeScaleInput(e.target.value)}
                  disabled={!canOperate}
                />
                {canOperate && (
                  <Button
                    variant="outline"
                    size="sm"
                    className="h-7"
                    onClick={() => void handleSaveTimeScale()}
                  >
                    应用
                  </Button>
                )}
              </div>
            </div>
          </div>

          <div className="border-b2-line-2 flex flex-wrap items-center justify-between gap-2 border-t pt-2.5">
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-muted-foreground text-xs">剧本：</span>
              {scenarios.map((s) => (
                <div key={s.name} className="inline-flex items-center gap-0.5">
                  <Button
                    variant={s.active ? "default" : "outline"}
                    size="sm"
                    className="h-7 text-xs"
                    disabled={!canOperate}
                    title={s.description}
                    onClick={() => void handleApplyScenario(s.name)}
                  >
                    {s.name}
                  </Button>
                  {!s.builtIn && canOperate && (
                    <Button
                      variant="ghost"
                      size="sm"
                      className="h-7 px-1.5"
                      aria-label={`删除场景 ${s.name}`}
                      onClick={() => void handleDeleteScenario(s.name)}
                    >
                      <Trash2Icon className="size-3.5" />
                    </Button>
                  )}
                </div>
              ))}
            </div>
            <div className="flex flex-wrap items-center gap-1.5">
              {canOperate && (
                <>
                  <Button
                    variant="outline"
                    size="sm"
                    className="h-7 text-xs"
                    onClick={() => void handleApplyScenario(config.scenario)}
                  >
                    恢复默认
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    className="h-7 text-xs"
                    onClick={() => setSaveDialogOpen(true)}
                  >
                    <SaveIcon className="mr-1 size-3.5" />
                    另存为场景
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    className="h-7 text-xs"
                    onClick={() => setImportDialogOpen(true)}
                  >
                    <UploadIcon className="mr-1 size-3.5" />
                    导入 YAML
                  </Button>
                </>
              )}
              <Button
                variant="outline"
                size="sm"
                className="h-7 text-xs"
                onClick={() => void handleExportYaml()}
              >
                <DownloadIcon className="mr-1 size-3.5" />
                导出 YAML
              </Button>
              <span className="text-muted-foreground hidden items-center gap-1 font-mono text-[11px] 2xl:inline-flex">
                <TerminalIcon className="size-3" />
                {status.resetCommand}
              </span>
            </div>
          </div>
        </div>
      )}

      {/* Telemetry HUD KPI Row */}
      <section className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <div className="border-b2-line bg-card flex items-center justify-between rounded-xl border px-4 py-2.5">
          <div>
            <div className="text-b2-muted text-xs">累计完成单据</div>
            <div className="mt-0.5 font-mono text-xl font-semibold tabular-nums">
              {telemetry.completed}
            </div>
          </div>
          <span className="bg-b2-paper border-b2-line-2 rounded-lg border px-2 py-1 font-mono text-[11px] text-emerald-600">
            THROUGHPUT
          </span>
        </div>
        <div className="border-b2-line bg-card flex items-center justify-between rounded-xl border px-4 py-2.5">
          <div>
            <div className="text-b2-muted text-xs">在岗 / 编制工人</div>
            <div className="mt-0.5 font-mono text-xl font-semibold tabular-nums">
              {telemetry.activeWorkers} / {telemetry.capacity}
            </div>
          </div>
          <span className="bg-b2-paper border-b2-line-2 text-b2-accent rounded-lg border px-2 py-1 font-mono text-[11px]">
            STAFF
          </span>
        </div>
        <div className="border-b2-line bg-card flex items-center justify-between rounded-xl border px-4 py-2.5">
          <div>
            <div className="text-b2-muted text-xs">全厂积压货箱</div>
            <div
              className={cn(
                "mt-0.5 font-mono text-xl font-semibold tabular-nums",
                telemetry.backlog >= 15 && "text-amber-600",
              )}
            >
              {telemetry.backlog}
            </div>
          </div>
          <span className="bg-b2-paper border-b2-line-2 text-b2-muted rounded-lg border px-2 py-1 font-mono text-[11px]">
            {telemetry.backlog >= 15 ? "BOTTLENECK" : "QUEUE"}
          </span>
        </div>
        <div className="border-b2-line bg-card flex items-center justify-between rounded-xl border px-4 py-2.5">
          <div>
            <div className="text-b2-muted text-xs">异常 / 拒绝</div>
            <div
              className={cn(
                "mt-0.5 font-mono text-xl font-semibold tabular-nums",
                telemetry.failed > 0 && "text-rose-600",
              )}
            >
              {telemetry.failed}
            </div>
          </div>
          <span className="bg-b2-paper border-b2-line-2 rounded-lg border px-2 py-1 font-mono text-[11px] text-rose-600">
            ALERTS
          </span>
        </div>
      </section>

      {/* Main Split: Interactive Factory Canvas + Character Inspector */}
      <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-[1fr_400px]">
        <DemoFactoryCanvas
          running={status?.state === "RUNNING"}
          timeScale={config?.global.timeScale ?? 1}
          roles={roles}
          roleConfigs={config?.roles ?? []}
          mockSync={mockSync}
          selectedNodeId={selectedNodeId}
          onSelectNode={setSelectedNodeId}
          liveTicker={liveTicker}
        />

        <DemoNodeInspector
          selectedNodeId={selectedNodeId}
          configVersion={config?.version ?? 0}
          roleCfg={selectedRoleCfg}
          roleStats={selectedRoleStats}
          roleActions={inspectorActions}
          mockSync={mockSync}
          canOperate={canOperate}
          onSaveRole={(patch) => {
            if (selectedRoleCfg) {
              void handleSaveRole(selectedRoleCfg, patch)
            }
          }}
          onSaveMockSync={(payload) => void handleSaveMockSync(payload)}
          onOpenFullGantt={(role, onlyFailed) => void handleOpenActions(role, onlyFailed)}
          onSelectDoc={(docCode) => void handleOpenTimeline(docCode, false)}
        />
      </div>

      {/* Collapsible Health & Errors Panel */}
      {report && (
        <div className="border-b2-line bg-card rounded-xl border">
          <button
            type="button"
            className="flex w-full flex-wrap items-center justify-between gap-2 px-4 py-3 text-left"
            onClick={() => setHealthExpanded((prev) => !prev)}
          >
            <div className="flex items-center gap-2">
              {healthExpanded ? (
                <ChevronDownIcon className="text-muted-foreground size-4" />
              ) : (
                <ChevronRightIcon className="text-muted-foreground size-4" />
              )}
              <h2 className="text-sm font-semibold">问题与健康面板</h2>
            </div>
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <Badge variant={report.dltOpenCount > 0 ? "destructive" : "secondary"}>
                DLT OPEN: {report.dltOpenCount}
              </Badge>
              <Badge variant={report.outboxDeadCount > 0 ? "destructive" : "secondary"}>
                Outbox DEAD: {report.outboxDeadCount}
              </Badge>
              <Badge variant={report.stuckDocuments.length > 0 ? "destructive" : "secondary"}>
                卡点单据: {report.stuckDocuments.length}
              </Badge>
              <Badge variant={report.invariantViolations.length > 0 ? "destructive" : "secondary"}>
                守恒违例: {report.invariantViolations.length}
              </Badge>
              {report.errorSummary.length > 0 && (
                <Badge variant="destructive">失败类型: {report.errorSummary.length}</Badge>
              )}
            </div>
          </button>

          {healthExpanded && (
            <div className="border-b2-line-2 border-t px-4 py-3">
              {report.stuckDocuments.length === 0 &&
              report.invariantViolations.length === 0 &&
              report.errorSummary.length === 0 ? (
                <div className="text-muted-foreground text-xs">当前无卡点、违例或报错记录。</div>
              ) : (
                <div className="grid gap-3 md:grid-cols-2">
                  {report.stuckDocuments.length > 0 && (
                    <div className="space-y-1 text-xs">
                      <div className="font-medium">卡点单据</div>
                      {report.stuckDocuments.slice(0, 5).map((doc) => (
                        <div
                          key={doc.docCode}
                          className="flex items-center justify-between rounded border px-2 py-1"
                        >
                          <button
                            type="button"
                            className="font-mono text-blue-600 hover:underline"
                            onClick={() => void handleOpenTimeline(doc.docCode)}
                          >
                            {doc.docCode}
                          </button>
                          <span className="text-muted-foreground">
                            {doc.currentStatus} · {doc.stuckSeconds}s
                          </span>
                        </div>
                      ))}
                    </div>
                  )}
                  {report.errorSummary.length > 0 && (
                    <div className="space-y-1 text-xs">
                      <div className="font-medium">
                        失败分布（角色 / 错误码，点击查看失败甘特图）
                      </div>
                      {report.errorSummary.slice(0, 6).map((item) => (
                        <button
                          key={`${item.role}-${item.errorCode ?? "none"}`}
                          type="button"
                          className="hover:bg-muted/50 flex w-full flex-col gap-0.5 rounded border px-2 py-1.5 text-left transition-colors"
                          onClick={() => void handleOpenActions(item.role, true)}
                        >
                          <div className="flex w-full items-center justify-between gap-2">
                            <span className="font-mono font-medium">
                              {item.role} / {item.errorCode ?? "HTTP"}
                            </span>
                            <span className="shrink-0 font-semibold text-rose-600">
                              {item.count}
                            </span>
                          </div>
                          {item.errorMsg && (
                            <div className="line-clamp-2 font-mono text-[11px] break-all text-rose-700">
                              {item.errorMsg}
                            </div>
                          )}
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              )}
            </div>
          )}
        </div>
      )}

      <DemoGanttDialog
        open={ganttOpen}
        onOpenChange={(open) => {
          setGanttOpen(open)
          if (!open) {
            setGanttRole(null)
            setSelectedTimeline(null)
          }
        }}
        mode={ganttMode}
        role={ganttRole}
        roleActions={ganttActions}
        timeline={selectedTimeline}
        initialOnlyFailed={ganttOnlyFailed}
        canReturnToRole={ganttRole !== null}
        onReturnToRole={() => setGanttMode("role")}
        onSelectDoc={(docCode) => void handleOpenTimeline(docCode, true)}
        onRefreshRole={
          ganttRole ? () => void handleOpenActions(ganttRole, ganttOnlyFailed) : undefined
        }
      />

      <Dialog open={saveDialogOpen} onOpenChange={setSaveDialogOpen}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>另存为自定义场景</DialogTitle>
            <DialogDescription>名称仅支持小写字母、数字、中划线和下划线。</DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <Field
              id="save-scenario-name"
              label="场景名称"
              value={saveScenarioName}
              onChange={setSaveScenarioName}
              disabled={false}
            />
            <Field
              id="save-scenario-desc"
              label="场景描述"
              value={saveScenarioDesc}
              onChange={setSaveScenarioDesc}
              disabled={false}
            />
            <div className="flex justify-end gap-2">
              <Button variant="outline" size="sm" onClick={() => setSaveDialogOpen(false)}>
                取消
              </Button>
              <Button size="sm" onClick={() => void handleSaveScenario()}>
                保存
              </Button>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      <Dialog open={importDialogOpen} onOpenChange={setImportDialogOpen}>
        <DialogContent className="max-w-xl">
          <DialogHeader>
            <DialogTitle>导入场景 YAML</DialogTitle>
            <DialogDescription>粘贴导出的 YAML 文本，保存并立即应用。</DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <textarea
              className="border-input bg-background h-56 w-full rounded-md border p-2 font-mono text-xs"
              value={importYamlText}
              onChange={(e) => setImportYamlText(e.target.value)}
              placeholder="name: custom-scenario&#10;global:&#10;  timeScale: 0.5"
            />
            <div className="flex justify-end gap-2">
              <Button variant="outline" size="sm" onClick={() => setImportDialogOpen(false)}>
                取消
              </Button>
              <Button size="sm" onClick={() => void handleImportYaml()}>
                导入并应用
              </Button>
            </div>
          </div>
        </DialogContent>
      </Dialog>
    </div>
  )
}
