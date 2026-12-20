// @vitest-environment jsdom
import * as demoApi from "@/lib/api/demo"
import { fireEvent, render, screen, waitFor } from "@testing-library/react"
import { describe, expect, it, vi } from "vitest"
import { DemoConsolePage } from "./demo-console-page"

vi.mock("@/lib/auth/auth-store", () => ({
  useAuth: () => ({
    user: { username: "admin", roles: ["ADMIN"], permissions: ["demo:view", "demo:operate"] },
  }),
  hasPermission: () => true,
}))

vi.mock("@/lib/api/demo", () => ({
  getDemoStatus: vi.fn(),
  getDemoConfig: vi.fn(),
  getDemoReport: vi.fn(),
  getDocumentTimeline: vi.fn(),
  listDemoRoles: vi.fn(),
  listDemoScenarios: vi.fn(),
  listRoleActions: vi.fn(),
  getMockSyncStatus: vi.fn(),
  patchDemoGlobal: vi.fn(),
  patchDemoRole: vi.fn(),
  patchMockSync: vi.fn(),
  startDemo: vi.fn(),
  pauseDemo: vi.fn(),
  applyDemoScenario: vi.fn(),
  saveDemoScenario: vi.fn(),
  deleteDemoScenario: vi.fn(),
  exportDemoScenarioYaml: vi.fn(),
  importDemoScenarioYaml: vi.fn(),
}))

describe("DemoConsolePage", () => {
  it("renders status, mock sync card and role cards", async () => {
    vi.mocked(demoApi.getDemoStatus).mockResolvedValue({
      state: "RUNNING",
      runId: "20261219-210000",
      scenario: "steady",
      uptimeSeconds: 42,
      resetCommand: "./scripts/demo-reset.sh",
    })
    vi.mocked(demoApi.getDemoConfig).mockResolvedValue({
      version: 1,
      scenario: "steady",
      global: { timeScale: 1 },
      roles: [
        {
          role: "picker",
          displayName: "拣货员",
          actor: "demo_picker",
          enabled: true,
          thinkTime: { distribution: "LOGNORMAL", p50Ms: 1200, p95Ms: 3000 },
          capacity: 2,
          pollIntervalMs: 2000,
          batchSize: 10,
          shift: { enabled: false, startHour: 9, endHour: 18, timezone: "Asia/Shanghai" },
          errorRate: 0,
          cancelRate: 0,
          duplicateSubmitRate: 0,
          claimEnabled: true,
          extra: {},
        },
      ],
    })
    vi.mocked(demoApi.listDemoRoles).mockResolvedValue([
      {
        role: "picker",
        displayName: "拣货员",
        actor: "demo_picker",
        enabled: true,
        inShift: true,
        capacity: 2,
        activeWorkers: 1,
        backlog: 5,
        completed: 12,
        failed: 1,
        successRate: 0.923,
        avgThinkMs: 1100,
        avgApiMs: 45,
      },
    ])
    vi.mocked(demoApi.listDemoScenarios).mockResolvedValue([
      { name: "steady", description: "稳态", active: true, builtIn: true },
    ])
    vi.mocked(demoApi.getDemoReport).mockResolvedValue({
      runId: "20261219-210000",
      scenario: "steady",
      generatedAt: "2026-12-19T13:00:00Z",
      stuckDocuments: [],
      invariantViolations: [],
      dltOpenCount: 0,
      outboxDeadCount: 0,
      errorSummary: [
        {
          role: "picker",
          errorCode: 5004,
          errorMsg: "可用库存不足: WH=DEMO-WH-MAIN, SKU=DEMO-SKU-02",
          count: 3,
        },
      ],
    })
    vi.mocked(demoApi.getMockSyncStatus).mockResolvedValue({
      available: true,
      running: true,
      config: {
        enabled: true,
        autoStart: false,
        intervalMs: 5000,
        initialDelayMs: 0,
        batchSize: 1,
        platforms: ["INDEPENDENT"],
        defaultShopCode: "WAVESSHOP",
        skuPool: [],
        skuRefreshMs: 60000,
        priceMin: 10,
        priceMax: 1000,
        qtyMin: 1,
        qtyMax: 5,
        itemsPerOrderMin: 1,
        itemsPerOrderMax: 3,
        codePrefix: "MOCK-",
      },
      stats: {
        lastTickAt: "2026-12-19T13:00:00Z",
        pulled: 1,
        published: 1,
        failed: 0,
        elapsedMs: 12,
      },
    })

    vi.mocked(demoApi.listRoleActions).mockResolvedValue([])
    render(<DemoConsolePage />)

    await waitFor(() => {
      expect(screen.getByText("演示控制台")).toBeTruthy()
    })
    expect(screen.getByText("运行批次：20261219-210000")).toBeTruthy()
    expect(screen.getByText("累计完成单据")).toBeTruthy()
    expect(screen.getByText("供应链模拟工厂（点击工位查看角色与调参）")).toBeTruthy()
    expect(screen.getByText("拣货员")).toBeTruthy()
    expect(screen.getByText("问题与健康面板")).toBeTruthy()
    expect(screen.getByText("甘特图流水 →")).toBeTruthy()
    expect(screen.getByText("可用库存不足: WH=DEMO-WH-MAIN, SKU=DEMO-SKU-02")).toBeTruthy()
    expect(screen.getByText("导出 YAML")).toBeTruthy()
    expect(screen.getByText("导入 YAML")).toBeTruthy()
    expect(screen.getByText("另存为场景")).toBeTruthy()
    expect(screen.getByText(/\.\/scripts\/demo-reset\.sh/)).toBeTruthy()

    vi.mocked(demoApi.listRoleActions).mockResolvedValue([
      {
        event: "ACTION",
        timestamp: "2026-12-20T04:08:36.041Z",
        runId: "20261219-210000",
        scenario: "steady",
        role: "picker",
        actor: "demo_picker",
        worker: "picker-1",
        action: "fulfillment.create",
        docType: "SALES_ORDER_TO_FULFILL",
        docCode: "MOCK-123",
        refCodes: {},
        fromStatus: "CONFIRMED",
        toStatus: null,
        waitMs: 120,
        thinkMs: 1474,
        apiMs: 12,
        result: "BIZ_ERROR",
        httpStatus: 200,
        errorCode: 5004,
        errorMsg: "可用库存不足: WH=DEMO-WH-MAIN, SKU=DEMO-SKU-02",
        traceId: "trace-abc",
      },
    ])
    fireEvent.click(screen.getByText("甘特图流水 →"))
    await waitFor(() => {
      expect(screen.getByText("角色甘特图流水：picker")).toBeTruthy()
      expect(screen.getByText(/错误原因 \[5004\]：可用库存不足/)).toBeTruthy()
    })
    fireEvent.keyDown(window, { key: "Escape" })

    vi.mocked(demoApi.patchDemoRole).mockResolvedValue({
      version: 2,
      scenario: "steady",
      global: { timeScale: 1 },
      roles: [
        {
          role: "picker",
          displayName: "拣货员",
          actor: "demo_picker",
          enabled: true,
          thinkTime: { distribution: "LOGNORMAL", p50Ms: 1200, p95Ms: 3000 },
          capacity: 5,
          pollIntervalMs: 2000,
          batchSize: 10,
          shift: { enabled: false, startHour: 9, endHour: 18, timezone: "Asia/Shanghai" },
          errorRate: 0,
          cancelRate: 0,
          duplicateSubmitRate: 0,
          claimEnabled: true,
          extra: {},
        },
      ],
    })
    const capInput = screen.getByLabelText("并发人手")
    fireEvent.change(capInput, { target: { value: "5" } })
    expect(screen.getByText("未保存")).toBeTruthy()
    fireEvent.click(screen.getByText("保存配置"))
    await waitFor(() => {
      expect(demoApi.patchDemoRole).toHaveBeenCalledWith(
        "picker",
        expect.objectContaining({ version: 1, capacity: 5 }),
      )
    })
  })
})
