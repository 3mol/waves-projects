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
import {
  DownloadIcon,
  PauseIcon,
  PlayIcon,
  RefreshCwIcon,
  SaveIcon,
  TerminalIcon,
  Trash2Icon,
  UploadIcon,
} from "lucide-react"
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
  const [report, setReport] = useState<DemoReport | null>(null)
  const [selectedRole, setSelectedRole] = useState<string | null>(null)
  const [roleActions, setRoleActions] = useState<ActionLogEntry[]>([])
  const [selectedTimeline, setSelectedTimeline] = useState<DocumentTimeline | null>(null)
  const [timelineOpen, setTimelineOpen] = useState(false)
  const [saveDialogOpen, setSaveDialogOpen] = useState(false)
  const [saveScenarioName, setSaveScenarioName] = useState("")
  const [saveScenarioDesc, setSaveScenarioDesc] = useState("")
  const [importDialogOpen, setImportDialogOpen] = useState(false)
  const [importYamlText, setImportYamlText] = useState("")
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

  async function handleOpenActions(role: string) {
    setSelectedRole(role)
    try {
      const actions = await listRoleActions(role, 50)
      setRoleActions(actions)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "加载角色流水失败")
      setRoleActions([])
    }
  }

  async function handleOpenTimeline(docCode: string) {
    try {
      const tl = await getDocumentTimeline(docCode)
      setSelectedTimeline(tl)
      setTimelineOpen(true)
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
              <span className="text-muted-foreground text-xs">场景：</span>
              {scenarios.map((s) => (
                <div key={s.name} className="inline-flex items-center gap-1">
                  <Button
                    variant={s.active ? "default" : "outline"}
                    size="sm"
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
                      aria-label={`删除场景 ${s.name}`}
                      onClick={() => void handleDeleteScenario(s.name)}
                    >
                      <Trash2Icon className="size-3.5" />
                    </Button>
                  )}
                </div>
              ))}
            </div>
            <div className="flex flex-wrap items-center gap-2">
              {canOperate && (
                <>
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => void handleApplyScenario(config.scenario)}
                  >
                    恢复场景默认
                  </Button>
                  <Button variant="outline" size="sm" onClick={() => setSaveDialogOpen(true)}>
                    <SaveIcon className="mr-1.5 size-3.5" />
                    另存为场景
                  </Button>
                  <Button variant="outline" size="sm" onClick={() => setImportDialogOpen(true)}>
                    <UploadIcon className="mr-1.5 size-3.5" />
                    导入 YAML
                  </Button>
                </>
              )}
              <Button variant="outline" size="sm" onClick={() => void handleExportYaml()}>
                <DownloadIcon className="mr-1.5 size-3.5" />
                导出 YAML
              </Button>
              <div className="text-muted-foreground flex items-center gap-1.5 font-mono text-xs">
                <TerminalIcon className="size-3.5" />
                硬重置：{status.resetCommand}
              </div>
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

      {report && (
        <div className="border-b2-line bg-card rounded-xl border p-4">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="font-semibold">问题与健康面板</h2>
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
            </div>
          </div>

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
                  <div className="font-medium">失败分布（角色 / 错误码）</div>
                  {report.errorSummary.slice(0, 6).map((item) => (
                    <div
                      key={`${item.role}-${item.errorCode ?? "none"}`}
                      className="flex items-center justify-between rounded border px-2 py-1"
                    >
                      <span className="font-mono">
                        {item.role} / {item.errorCode ?? "HTTP"}
                      </span>
                      <span className="font-semibold">{item.count}</span>
                    </div>
                  ))}
                </div>
              )}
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
              onViewActions={() => void handleOpenActions(roleCfg.role)}
            />
          )
        })}
      </div>

      <Dialog open={selectedRole !== null} onOpenChange={(open) => !open && setSelectedRole(null)}>
        <DialogContent className="max-h-[80vh] max-w-3xl overflow-y-auto">
          <DialogHeader>
            <DialogTitle>角色动作流水：{selectedRole}</DialogTitle>
            <DialogDescription>最近 50 条动作记录，点击单据编码查看时间线。</DialogDescription>
          </DialogHeader>
          <div className="space-y-2 text-xs">
            {roleActions.length === 0 ? (
              <div className="text-muted-foreground">暂无动作记录。</div>
            ) : (
              roleActions.map((act, idx) => (
                <div
                  key={`${act.docCode}-${act.timestamp}-${idx}`}
                  className="flex flex-wrap items-center justify-between gap-2 rounded border p-2"
                >
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant={act.result === "SUCCESS" ? "default" : "destructive"}>
                      {act.result}
                    </Badge>
                    <span className="font-mono">{act.action}</span>
                    <button
                      type="button"
                      className="font-mono text-blue-600 hover:underline"
                      onClick={() => void handleOpenTimeline(act.docCode)}
                    >
                      {act.docCode}
                    </button>
                  </div>
                  <div className="text-muted-foreground">
                    think {act.thinkMs}ms · api {act.apiMs}ms
                    {act.errorCode ? ` · err ${act.errorCode}` : ""}
                  </div>
                </div>
              ))
            )}
          </div>
        </DialogContent>
      </Dialog>

      <Dialog open={timelineOpen} onOpenChange={setTimelineOpen}>
        <DialogContent className="max-h-[80vh] max-w-2xl overflow-y-auto">
          <DialogHeader>
            <DialogTitle>单据时间线：{selectedTimeline?.docCode ?? "-"}</DialogTitle>
            <DialogDescription>
              {selectedTimeline
                ? `${selectedTimeline.docType} · 当前状态 ${selectedTimeline.currentStatus}`
                : "未找到该单据的追踪记录"}
            </DialogDescription>
          </DialogHeader>
          {selectedTimeline && (
            <div className="space-y-2 text-xs">
              {selectedTimeline.stages.map((st, idx) => (
                <div
                  key={`${st.timestamp}-${idx}`}
                  className="flex flex-wrap items-center justify-between gap-2 rounded border p-2"
                >
                  <div className="flex items-center gap-2">
                    <Badge variant={st.result === "SUCCESS" ? "default" : "destructive"}>
                      {st.stage}
                    </Badge>
                    <span>{st.role}</span>
                    <span className="font-mono">{st.action}</span>
                  </div>
                  <div className="text-muted-foreground">
                    {st.durationMs}ms{st.traceId ? ` · trace ${st.traceId.slice(0, 8)}` : ""}
                  </div>
                </div>
              ))}
            </div>
          )}
        </DialogContent>
      </Dialog>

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

function RoleCard({
  roleCfg,
  stats,
  canOperate,
  onSave,
  onViewActions,
}: {
  roleCfg: RoleConfig
  stats?: RoleRuntimeStats
  canOperate: boolean
  onSave: (patch: Partial<RoleConfig>) => void
  onViewActions: () => void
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
        <div className="flex items-center gap-2">
          <Button size="sm" variant="outline" onClick={onViewActions}>
            查看流水
          </Button>
          {canOperate && (
            <Button
              size="sm"
              variant="outline"
              onClick={() => onSave({ enabled: !roleCfg.enabled })}
            >
              {roleCfg.enabled ? "停用" : "启用"}
            </Button>
          )}
        </div>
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
