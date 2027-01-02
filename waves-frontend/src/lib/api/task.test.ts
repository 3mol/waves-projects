import {
  createExportTask,
  getTask,
  listTasks,
  searchDatasource,
  taskInputUrl,
  taskResultUrl,
  templateFileUrl,
} from "@/lib/api/task"
import { afterEach, describe, expect, it, vi } from "vitest"

const taskPayload = {
  taskCode: "T-001",
  type: "goods-import",
  category: "IMPORT",
  status: "RUNNING",
  totalRows: 10,
  processedRows: 3,
  failedRows: 0,
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
}

function stubFetchOk(data: unknown) {
  // 显式声明 fetch 参数签名，让 mock.calls 元组带 input/init 类型供断言使用
  const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
    status: 200,
    json: async () => ({ code: 200, message: "ok", data }),
  }))
  vi.stubGlobal("fetch", fetchMock)
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe("task API 查询参数过滤", () => {
  it("listTasks：无筛选时不携带任何 query（undefined 不落 URL）", async () => {
    const fetchMock = stubFetchOk([taskPayload])
    await listTasks()
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/task")
  })

  it("listTasks：仅传 category 时只拼 category，status 不出现", async () => {
    const fetchMock = stubFetchOk([taskPayload])
    await listTasks("EXPORT")
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/task?category=EXPORT")
  })

  it("listTasks：category 与 status 同时出现", async () => {
    const fetchMock = stubFetchOk([taskPayload])
    await listTasks("IMPORT", "RUNNING")
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/task?category=IMPORT&status=RUNNING")
  })

  it("getTask：taskCode 经 encodeURIComponent 编码", async () => {
    const fetchMock = stubFetchOk(taskPayload)
    await getTask("T/1 2026")
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/task/T%2F1%202026")
  })
})

describe("task API 请求体序列化与解包", () => {
  it("createExportTask：params 对象序列化为 paramsJson 字符串", async () => {
    const fetchMock = stubFetchOk(taskPayload)
    await createExportTask("goods-export", { status: "ON_SALE", keyword: "手机" })
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/task/export")
    expect(init?.method).toBe("POST")
    expect(init?.body).toBe(
      JSON.stringify({ type: "goods-export", paramsJson: '{"status":"ON_SALE","keyword":"手机"}' }),
    )
  })

  it("createExportTask：params 缺省序列化为空对象", async () => {
    const fetchMock = stubFetchOk(taskPayload)
    await createExportTask("goods-export")
    expect(fetchMock.mock.calls[0]?.[1]?.body).toBe(
      JSON.stringify({ type: "goods-export", paramsJson: "{}" }),
    )
  })

  it("searchDatasource：path / keyword 编码，mode 默认 fuzzy", async () => {
    const fetchMock = stubFetchOk([{ code: "SKU-001", name: "测试 SKU" }])
    await searchDatasource("/sku/list", "SKU 1")
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/task/datasource?path=%2Fsku%2Flist&keyword=SKU%201&mode=fuzzy",
    )
  })

  it("searchDatasource：mode=exact 时显式携带", async () => {
    const fetchMock = stubFetchOk([])
    await searchDatasource("/sku/list", "SKU-001", "exact")
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/task/datasource?path=%2Fsku%2Flist&keyword=SKU-001&mode=exact",
    )
  })
})

describe("task 文件 URL 纯函数（不走 fetch）", () => {
  it("templateFileUrl / taskResultUrl / taskInputUrl 均以 /api 前缀生成并编码", () => {
    expect(templateFileUrl("goods import")).toBe("/api/task/template/goods%20import/file")
    expect(taskResultUrl("T-001")).toBe("/api/task/T-001/result")
    expect(taskInputUrl("T-001")).toBe("/api/task/T-001/input")
  })
})
