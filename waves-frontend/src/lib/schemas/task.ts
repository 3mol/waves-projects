import { z } from "zod"

/** 任务中心 / 导入导出框架契约（对应 waves-task TemplateController / TaskController）。 */

export const TemplateColumnSchema = z.object({
  order: z.number(),
  header: z.string(),
  required: z.boolean(),
  dataType: z.enum(["TEXT", "NUMBER", "DATE", "DICT"]),
  example: z.string(),
  dataSource: z.string().nullable(),
  enumValues: z.array(z.object({ code: z.string(), name: z.string() })).nullable(),
})
export type TemplateColumn = z.infer<typeof TemplateColumnSchema>

export const TemplateSummarySchema = z.object({
  type: z.string(),
  name: z.string(),
  columns: z.number(),
})
export type TemplateSummary = z.infer<typeof TemplateSummarySchema>

export const TemplateDescriptorSchema = z.object({
  type: z.string(),
  name: z.string(),
  columns: z.array(TemplateColumnSchema),
})
export type TemplateDescriptor = z.infer<typeof TemplateDescriptorSchema>

export const DatasourceOptionSchema = z.object({
  code: z.string(),
  name: z.string(),
})
export type DatasourceOption = z.infer<typeof DatasourceOptionSchema>

export const TaskStatusSchema = z.enum([
  "PENDING",
  "RUNNING",
  "SUCCESS",
  "FAILED",
  "PARTIAL_SUCCESS",
  "CANCELLED",
])
export type TaskStatus = z.infer<typeof TaskStatusSchema>

export const TaskCategorySchema = z.enum(["IMPORT", "EXPORT", "BACKGROUND"])
export type TaskCategory = z.infer<typeof TaskCategorySchema>

export const TaskResponseSchema = z.object({
  taskCode: z.string(),
  type: z.string(),
  category: TaskCategorySchema,
  status: TaskStatusSchema,
  inputFileUrl: z.string().nullable().optional(),
  inputFileName: z.string().nullable().optional(),
  outputFileUrl: z.string().nullable().optional(),
  paramsJson: z.string().optional(),
  totalRows: z.number(),
  processedRows: z.number(),
  failedRows: z.number(),
  startedAt: z.string().nullable().optional(),
  finishedAt: z.string().nullable().optional(),
  errorMessage: z.string().nullable().optional(),
  cancelledBy: z.string().nullable().optional(),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type TaskResponse = z.infer<typeof TaskResponseSchema>

export const TaskStatusLabels: Record<TaskStatus, string> = {
  PENDING: "等待中",
  RUNNING: "执行中",
  SUCCESS: "成功",
  FAILED: "失败",
  PARTIAL_SUCCESS: "部分成功",
  CANCELLED: "已取消",
}

export const TaskCategoryLabels: Record<TaskCategory, string> = {
  IMPORT: "导入",
  EXPORT: "导出",
  BACKGROUND: "后台任务",
}

export const RowStatusSchema = z.enum(["PENDING", "CHECKED", "SKIPPED", "SUCCESS", "FAILED"])
export type RowStatus = z.infer<typeof RowStatusSchema>

export const TaskRowSchema = z.object({
  /** Excel 行号（表头=1，数据从 2 起），按行号对位表格行。 */
  rowIndex: z.number(),
  rowKey: z.string().nullable(),
  status: RowStatusSchema,
  stage: z.string().nullable(),
  errorMessage: z.string().nullable(),
  /** 该行原始数据（header→value 的 JSON），失败行编辑重导的数据来源。 */
  payload: z.string().nullable(),
})
export type TaskRow = z.infer<typeof TaskRowSchema>

/** 行级状态 → 「预检查状态」列文案。 */
export const RowPrecheckLabels: Record<RowStatus, string> = {
  PENDING: "检查中",
  CHECKED: "已检查",
  SKIPPED: "有问题",
  SUCCESS: "已检查",
  FAILED: "已检查",
}

/** 行级状态 → 「导入状态」列文案（整单被闸门阻止时由调用方把 CHECKED 显示为「未导入」）。 */
export const RowImportLabels: Record<RowStatus, string> = {
  PENDING: "待导入",
  CHECKED: "待导入",
  SKIPPED: "—",
  SUCCESS: "完成",
  FAILED: "失败",
}
