import { Toaster } from "@/components/ui/sonner"
import type { Decorator } from "@storybook/react"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import "../src/index.css"

/**
 * 集成组件调试用的 fetch mock：拦截 /api/task/**，返回与后端契约一致的假数据，
 * 不依赖任何服务即可在 Storybook 里调模板描述符、下拉搜索、任务创建/轮询全链路。
 * 想连真实后端：STORYBOOK_REAL_API=1 pnpm storybook（走 Vite proxy 不生效时
 * 需在 main.ts 的 viteFinal 里自行配置 server.proxy）。
 */
const realApi = process.env.STORYBOOK_REAL_API === "1"

const TEMPLATE = {
  type: "importer.goods.sku",
  name: "SKU 导入",
  columns: [
    {
      order: 1,
      header: "skuCode",
      required: true,
      dataType: "TEXT",
      example: "SKU-RED-XL",
      dataSource: null,
      enumValues: null,
    },
    {
      order: 2,
      header: "name",
      required: true,
      dataType: "TEXT",
      example: "红色加厚 XL",
      dataSource: null,
      enumValues: null,
    },
    {
      order: 3,
      header: "spuCode",
      required: true,
      dataType: "DICT",
      example: "SPU-001",
      dataSource: "/api/spu/options",
      enumValues: null,
    },
    {
      order: 4,
      header: "price",
      required: true,
      dataType: "NUMBER",
      example: "199.00",
      dataSource: null,
      enumValues: null,
    },
    {
      order: 5,
      header: "status",
      required: true,
      dataType: "DICT",
      example: "ON_SALE",
      dataSource: "",
      enumValues: [
        { code: "ON_SALE", name: "ON_SALE" },
        { code: "OFF_SALE", name: "OFF_SALE" },
      ],
    },
  ],
}

const TASKS = [
  {
    taskCode: "TASK-20261118-0001",
    type: "importer.goods.sku",
    category: "IMPORT",
    status: "PARTIAL_SUCCESS",
    inputFileUrl: "fake:///input",
    outputFileUrl: "fake:///output",
    paramsJson: "",
    totalRows: 4,
    processedRows: 4,
    failedRows: 1,
    startedAt: "2026-11-18T10:00:00",
    finishedAt: "2026-11-18T10:00:12",
    errorMessage: null,
  },
  {
    taskCode: "TASK-20261118-0002",
    type: "importer.goods.sku",
    category: "EXPORT",
    status: "RUNNING",
    inputFileUrl: null,
    outputFileUrl: null,
    paramsJson: "",
    totalRows: 1000,
    processedRows: 623,
    failedRows: 0,
    startedAt: "2026-11-18T10:01:00",
    finishedAt: null,
    errorMessage: null,
  },
  {
    taskCode: "TASK-20261118-0003",
    type: "importer.goods.sku",
    category: "IMPORT",
    status: "RUNNING",
    inputFileUrl: "fake:///input",
    outputFileUrl: null,
    paramsJson: "",
    totalRows: 4,
    processedRows: 2,
    failedRows: 0,
    startedAt: "2026-11-18T10:02:00",
    finishedAt: null,
    errorMessage: null,
  },
]

/** 行级明细 mock：混合各状态（SUCCESS/FAILED/SKIPPED/PENDING），payload 为 header→value JSON。 */
const ROWS: Record<string, unknown[]> = {
  "TASK-20261118-0001": [
    {
      rowIndex: 2,
      rowKey: "SKU-001",
      status: "SUCCESS",
      stage: "EXECUTE",
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-001",
        name: "红色卫衣",
        spuCode: "SPU-001",
        price: "199",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 3,
      rowKey: "SKU-002",
      status: "SUCCESS",
      stage: "EXECUTE",
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-002",
        name: "蓝色牛仔裤",
        spuCode: "SPU-002",
        price: "299",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 4,
      rowKey: "SKU-DUP",
      status: "FAILED",
      stage: "EXECUTE",
      errorMessage: "save 接口返回失败: /api/sku/single code=1006 message=SKU编码已存在: SKU-DUP",
      payload: JSON.stringify({
        skuCode: "SKU-DUP",
        name: "白色T恤",
        spuCode: "SPU-003",
        price: "99",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 5,
      rowKey: "",
      status: "SKIPPED",
      stage: "VALIDATE",
      errorMessage: "必填字段为空：skuCode",
      payload: JSON.stringify({
        skuCode: "",
        name: "漏填编码",
        spuCode: "SPU-001",
        price: "59",
        status: "ON_SALE",
      }),
    },
  ],
  "TASK-20261118-0003": [
    {
      rowIndex: 2,
      rowKey: "SKU-001",
      status: "SUCCESS",
      stage: "EXECUTE",
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-001",
        name: "红色卫衣",
        spuCode: "SPU-001",
        price: "199",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 3,
      rowKey: "SKU-002",
      status: "CHECKED",
      stage: null,
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-002",
        name: "蓝色牛仔裤",
        spuCode: "SPU-002",
        price: "299",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 4,
      rowKey: "SKU-003",
      status: "PENDING",
      stage: null,
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-003",
        name: "黑色袜子",
        spuCode: "SPU-001",
        price: "19",
        status: "ON_SALE",
      }),
    },
    {
      rowIndex: 5,
      rowKey: "SKU-004",
      status: "PENDING",
      stage: null,
      errorMessage: null,
      payload: JSON.stringify({
        skuCode: "SKU-004",
        name: "灰色帽子",
        spuCode: "SPU-002",
        price: "39",
        status: "ON_SALE",
      }),
    },
  ],
}

function json(dto: unknown, status = 200): Response {
  return new Response(JSON.stringify(dto), {
    status,
    headers: { "Content-Type": "application/json" },
  })
}

function ok(data: unknown): Response {
  return json({ code: 200, message: "success", data })
}

function mockFetch(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  const url = typeof input === "string" ? input : input.toString()
  const path = url.replace(/^https?:\/\/[^/]+/, "")
  const method = (init?.method ?? "GET").toUpperCase()

  if (path === "/api/task/template" && method === "GET") {
    return Promise.resolve(
      ok([{ type: TEMPLATE.type, name: TEMPLATE.name, columns: TEMPLATE.columns.length }]),
    )
  }
  if (path.startsWith("/api/task/template/") && path.endsWith("/file")) {
    return Promise.resolve(new Response(new ArrayBuffer(8), { status: 200 }))
  }
  if (path.startsWith("/api/task/template/")) {
    return Promise.resolve(ok(TEMPLATE))
  }
  if (path === "/api/task/datasource-existence" && method === "POST") {
    const spus = [
      { code: "SPU-001", name: "红色卫衣" },
      { code: "SPU-002", name: "蓝色牛仔裤" },
      { code: "SPU-003", name: "白色T恤" },
      { code: "SPU-004", name: "运动连帽衫" },
      { code: "SPU-005", name: "羊毛针织衫" },
      { code: "SPU-006", name: "轻薄冲锋衣" },
    ]
    let values: string[] = []
    if (typeof init?.body === "string") {
      try {
        const parsed = JSON.parse(init.body) as { values?: string[] }
        values = parsed.values ?? []
      } catch {
        values = []
      }
    }
    return Promise.resolve(
      ok(
        values.map((value) => {
          const hit = spus.find((s) => s.code === value)
          return { value, exists: hit != null, name: hit?.name ?? null }
        }),
      ),
    )
  }
  if (path === "/api/task/datasource" || path.startsWith("/api/task/datasource?")) {
    const sp = new URL(url, "http://localhost").searchParams
    const kw = (sp.get("keyword") ?? "").trim()
    const mode = sp.get("mode") ?? "fuzzy"
    const spus = [
      { code: "SPU-001", name: "红色卫衣" },
      { code: "SPU-002", name: "蓝色牛仔裤" },
      { code: "SPU-003", name: "白色T恤" },
      { code: "SPU-004", name: "运动连帽衫" },
      { code: "SPU-005", name: "羊毛针织衫" },
      { code: "SPU-006", name: "轻薄冲锋衣" },
    ]
    if (mode === "exact") {
      return Promise.resolve(ok(spus.filter((s) => s.code === kw)))
    }
    return Promise.resolve(
      ok(
        kw
          ? spus.filter(
              (s) => s.name.includes(kw) || s.code.toLowerCase().includes(kw.toLowerCase()),
            )
          : spus,
      ),
    )
  }
  if (
    path === "/api/task/import" ||
    path === "/api/task/import-rows" ||
    path === "/api/task/export"
  ) {
    return Promise.resolve(ok(TASKS[2]))
  }
  if (path === "/api/task" && method === "GET") {
    return Promise.resolve(ok(TASKS))
  }
  // 行级明细轮询：按 taskCode 返回 mock（未配置的任务返回空）
  const rowsMatch = path.match(/^\/api\/task\/([^/]+)\/rows$/)
  if (rowsMatch) {
    return Promise.resolve(ok(ROWS[decodeURIComponent(rowsMatch[1])] ?? []))
  }
  const taskMatch = path.match(/^\/api\/task\/([^/]+)$/)
  if (taskMatch && method === "GET") {
    const code = decodeURIComponent(taskMatch[1])
    return Promise.resolve(ok(TASKS.find((t) => t.taskCode === code) ?? TASKS[0]))
  }
  return Promise.resolve(ok(null))
}

const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: false, refetchInterval: false } },
})

export const decorators: Decorator[] = [
  (Story) => {
    if (!realApi && typeof window !== "undefined") {
      window.fetch = mockFetch as typeof fetch
    }
    return (
      <QueryClientProvider client={queryClient}>
        <Story />
        <Toaster />
        <div id="portal" style={{ position: "fixed", left: 0, top: 0, zIndex: 9999 }} />
      </QueryClientProvider>
    )
  },
]

const preview = {
  parameters: {
    controls: {
      matchers: {
        color: /(background|color)$/i,
        date: /Date$/i,
      },
    },
  },
  decorators,
}

export default preview
