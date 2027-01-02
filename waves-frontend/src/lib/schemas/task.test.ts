import {
  DatasourceOptionSchema,
  RowImportLabels,
  RowPrecheckLabels,
  RowStatusSchema,
  TaskCategoryLabels,
  TaskCategorySchema,
  TaskResponseSchema,
  TaskRowSchema,
  TaskStatusLabels,
  TaskStatusSchema,
  TemplateColumnSchema,
  TemplateDescriptorSchema,
  TemplateSummarySchema,
} from "@/lib/schemas/task"
import { describe, expect, it } from "vitest"

// task 域 schema 有意保持默认 strip（非 strict，见 schemas/common.ts 契约说明仅约束各域主实体），
// 多余字段会被剥离而非报错——此处如实断言该行为，防止误升级为 strict 时无感知。

const columnPayload = {
  order: 1,
  header: "SKU 编码",
  required: true,
  dataType: "TEXT",
  example: "SKU-001",
  dataSource: "sku",
  enumValues: null,
}

const templatePayload = {
  type: "goods-import",
  name: "商品导入",
  columns: [columnPayload],
}

const taskPayload = {
  taskCode: "T-001",
  type: "goods-import",
  category: "IMPORT",
  status: "RUNNING",
  inputFileUrl: "/api/task/T-001/input",
  inputFileName: "goods.xlsx",
  paramsJson: '{"page":1}',
  totalRows: 100,
  processedRows: 40,
  failedRows: 2,
  startedAt: "2026-01-01T00:00:00",
  finishedAt: null,
  errorMessage: null,
  cancelledBy: null,
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-01T00:00:00",
}

const rowPayload = {
  rowIndex: 2,
  rowKey: "SKU-001",
  status: "CHECKED",
  stage: "PRECHECK",
  errorMessage: null,
  payload: '{"SKU 编码":"SKU-001"}',
}

describe("task 域响应契约", () => {
  it("TemplateColumnSchema 解析真实形状（dataSource / enumValues 可空）", () => {
    expect(TemplateColumnSchema.parse(columnPayload)).toEqual(columnPayload)
    expect(
      TemplateColumnSchema.parse({ ...columnPayload, dataSource: null, enumValues: null })
        .dataSource,
    ).toBe(null)
  })

  it("TemplateColumnSchema：dataType 枚举外的值被拒绝", () => {
    const parsed = TemplateColumnSchema.safeParse({ ...columnPayload, dataType: "BOOLEAN" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("dataType")
    }
  })

  it("TemplateColumnSchema：缺 header 字段被拒绝（错误定位到 path）", () => {
    const { header: _header, ...missing } = columnPayload
    const parsed = TemplateColumnSchema.safeParse(missing)
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("header")
    }
  })

  it("TemplateColumnSchema 非 strict：多余字段被剥离而非报错", () => {
    const parsed = TemplateColumnSchema.parse({ ...columnPayload, extra: "dropped" })
    expect(parsed).toEqual(columnPayload)
  })

  it("TemplateSummarySchema / TemplateDescriptorSchema / DatasourceOptionSchema 解析", () => {
    expect(
      TemplateSummarySchema.parse({ type: "goods-import", name: "商品导入", columns: 8 }),
    ).toEqual({ type: "goods-import", name: "商品导入", columns: 8 })
    expect(TemplateDescriptorSchema.parse(templatePayload)).toEqual(templatePayload)
    expect(DatasourceOptionSchema.parse({ code: "SKU-001", name: "测试 SKU" })).toEqual({
      code: "SKU-001",
      name: "测试 SKU",
    })
  })

  it("TemplateDescriptorSchema：columns 内元素类型错误被拒绝（嵌套校验）", () => {
    const parsed = TemplateDescriptorSchema.safeParse({
      ...templatePayload,
      columns: [{ ...columnPayload, order: "1" }],
    })
    expect(parsed.success).toBe(false)
  })

  it("TaskResponseSchema 解析真实形状（含可空可选字段）", () => {
    expect(TaskResponseSchema.parse(taskPayload)).toEqual(taskPayload)
    // 最小形状：可空可选字段全部缺省也应通过
    expect(
      TaskResponseSchema.safeParse({
        taskCode: "T-002",
        type: "goods-export",
        category: "EXPORT",
        status: "PENDING",
        totalRows: 0,
        processedRows: 0,
        failedRows: 0,
        createdAt: "2026-01-01T00:00:00",
        updatedAt: "2026-01-01T00:00:00",
      }).success,
    ).toBe(true)
  })

  it("TaskResponseSchema：status / category 枚举外的值被拒绝", () => {
    const badStatus = TaskResponseSchema.safeParse({ ...taskPayload, status: "PAUSED" })
    expect(badStatus.success).toBe(false)
    if (!badStatus.success) {
      expect(badStatus.error.issues[0]?.path).toContain("status")
    }

    const badCategory = TaskResponseSchema.safeParse({ ...taskPayload, category: "CLEANUP" })
    expect(badCategory.success).toBe(false)
  })

  it("TaskResponseSchema：totalRows 类型漂移（字符串）被拒绝", () => {
    const parsed = TaskResponseSchema.safeParse({ ...taskPayload, totalRows: "100" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("totalRows")
    }
  })

  it("TaskRowSchema 解析真实形状，rowKey / payload 允许 null", () => {
    expect(TaskRowSchema.parse(rowPayload)).toEqual(rowPayload)
    expect(
      TaskRowSchema.parse({ ...rowPayload, rowKey: null, payload: null, stage: null }).rowKey,
    ).toBe(null)
  })

  it("TaskRowSchema：status 枚举外的值被拒绝", () => {
    const parsed = TaskRowSchema.safeParse({ ...rowPayload, status: "IMPORTED" })
    expect(parsed.success).toBe(false)
  })
})

describe("task 状态映射（导入中心展示文案）", () => {
  it("TaskStatusSchema 枚举与 TaskStatusLabels 映射一一对应", () => {
    const statuses = TaskStatusSchema.options
    expect(statuses.length).toBeGreaterThan(0)
    for (const status of statuses) {
      expect(TaskStatusLabels[status]).toBeTruthy()
    }
  })

  it("TaskCategorySchema 枚举与 TaskCategoryLabels 映射一一对应", () => {
    for (const category of TaskCategorySchema.options) {
      expect(TaskCategoryLabels[category]).toBeTruthy()
    }
  })

  it("RowStatusSchema 枚举与预检查 / 导入状态列文案映射一一对应", () => {
    for (const status of RowStatusSchema.options) {
      expect(RowPrecheckLabels[status]).toBeTruthy()
      expect(RowImportLabels[status]).toBeTruthy()
    }
  })

  it("SKIPPED 行（有问题）不参与导入，导入状态显示占位符", () => {
    expect(RowImportLabels.SKIPPED).toBe("—")
    expect(RowImportLabels.SUCCESS).toBe("完成")
    expect(RowImportLabels.FAILED).toBe("失败")
  })
})
