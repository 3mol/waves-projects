import { apiFetchRaw, apiGet, apiPost, apiPostFormData } from "@/lib/api/client"
import type {
  DatasourceOption,
  TaskCategory,
  TaskResponse,
  TaskRow,
  TaskStatus,
  TemplateDescriptor,
  TemplateSummary,
} from "@/lib/schemas/task"
import {
  DatasourceOptionSchema,
  TaskResponseSchema,
  TaskRowSchema,
  TemplateDescriptorSchema,
  TemplateSummarySchema,
} from "@/lib/schemas/task"
import { z } from "zod"

/** 任务中心 / 导入导出 API（对应 waves-task /api/task/**）。 */

export function listTemplates(): Promise<TemplateSummary[]> {
  return apiGet("/task/template", TemplateSummarySchema.array())
}

export function getTemplate(type: string): Promise<TemplateDescriptor> {
  return apiGet(`/task/template/${encodeURIComponent(type)}`, TemplateDescriptorSchema)
}

export function templateFileUrl(type: string): string {
  return `/api/task/template/${encodeURIComponent(type)}/file`
}

export function createImportTask(type: string, file: File): Promise<TaskResponse> {
  const form = new FormData()
  form.append("type", type)
  form.append("file", file)
  return apiPostFormData("/task/import", TaskResponseSchema, form)
}

export function createImportRows(
  type: string,
  rows: Record<string, string>[],
): Promise<TaskResponse> {
  return apiPost("/task/import-rows", TaskResponseSchema, { type, rows })
}

export function createExportTask(
  type: string,
  params: Record<string, string> = {},
): Promise<TaskResponse> {
  return apiPost("/task/export", TaskResponseSchema, {
    type,
    paramsJson: JSON.stringify(params),
  })
}

export function getTask(taskCode: string): Promise<TaskResponse> {
  return apiGet(`/task/${encodeURIComponent(taskCode)}`, TaskResponseSchema)
}

export function getTaskRows(taskCode: string): Promise<TaskRow[]> {
  return apiGet(`/task/${encodeURIComponent(taskCode)}/rows`, TaskRowSchema.array())
}

export function listTasks(category?: TaskCategory, status?: TaskStatus): Promise<TaskResponse[]> {
  const params = new URLSearchParams()
  if (category) params.set("category", category)
  if (status) params.set("status", status)
  const qs = params.toString()
  return apiGet(`/task${qs ? `?${qs}` : ""}`, TaskResponseSchema.array())
}

export function cancelTask(taskCode: string): Promise<TaskResponse> {
  return apiPost(`/task/${encodeURIComponent(taskCode)}/cancel`, TaskResponseSchema)
}

export function taskResultUrl(taskCode: string): string {
  return `/api/task/${encodeURIComponent(taskCode)}/result`
}

export function taskInputUrl(taskCode: string): string {
  return `/api/task/${encodeURIComponent(taskCode)}/input`
}

/** 拉取导入原始文件并解析为行数据（任务列表预览用）。 */
export async function fetchTaskInput(taskCode: string): Promise<ArrayBuffer> {
  const res = await apiFetchRaw(`/task/${encodeURIComponent(taskCode)}/input`)
  if (!res.ok) {
    throw new Error(`下载导入文件失败（HTTP ${res.status}）`)
  }
  return res.arrayBuffer()
}

/**
 * 数据源检索：mode=fuzzy（默认，模糊 + limit 截断，下拉搜索用）；
 * mode=exact（精确匹配 0..1 条，失焦存在性校验用——模糊+前端比对会被截断误判）。
 */
export function searchDatasource(
  path: string,
  keyword: string,
  mode: "fuzzy" | "exact" = "fuzzy",
): Promise<DatasourceOption[]> {
  return apiGet(
    `/task/datasource?path=${encodeURIComponent(path)}&keyword=${encodeURIComponent(keyword)}&mode=${mode}`,
    DatasourceOptionSchema.array(),
  )
}

/** 批量存在性单项：value + 是否存在（+展示名）。 */
export const DatasourceExistenceSchema = z.object({
  value: z.string(),
  exists: z.boolean(),
  name: z.string().nullable().optional(),
})
export type DatasourceExistence = z.infer<typeof DatasourceExistenceSchema>

/** 批量存在性（在线表格整列校验用）：一次查询整列值，不存在的格子标红。 */
export function checkDatasourceExistence(
  path: string,
  values: string[],
): Promise<DatasourceExistence[]> {
  return apiPost("/task/datasource-existence", DatasourceExistenceSchema.array(), {
    path,
    values,
  })
}
