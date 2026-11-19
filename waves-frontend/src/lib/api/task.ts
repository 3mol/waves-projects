import { ApiError } from "@/lib/api/client"
import { ResponseDto } from "@/lib/schemas/common"
import type {
  DatasourceOption,
  TaskCategory,
  TaskResponse,
  TaskRow,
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
import type { ZodType } from "zod"
import { z } from "zod"

/** 任务中心 / 导入导出 API（对应 waves-task /api/task/**）。 */

async function parseDto<T>(res: Response, schema: ZodType<T>): Promise<T> {
  let json: unknown
  try {
    json = await res.json()
  } catch {
    throw new ApiError(-1, `后端返回非 JSON 响应（HTTP ${res.status}）`, res.status)
  }
  const parsed = ResponseDto(schema).safeParse(json)
  if (!parsed.success) {
    throw new ApiError(-1, `响应结构不匹配契约：${parsed.error.message}`, res.status)
  }
  if (parsed.data.code !== 200) {
    throw new ApiError(parsed.data.code, parsed.data.message, res.status)
  }
  return parsed.data.data as T
}

export function listTemplates(): Promise<TemplateSummary[]> {
  return fetch("/api/task/template").then((r) => parseDto(r, TemplateSummarySchema.array()))
}

export function getTemplate(type: string): Promise<TemplateDescriptor> {
  return fetch(`/api/task/template/${encodeURIComponent(type)}`).then((r) =>
    parseDto(r, TemplateDescriptorSchema),
  )
}

export function templateFileUrl(type: string): string {
  return `/api/task/template/${encodeURIComponent(type)}/file`
}

export function createImportTask(type: string, file: File): Promise<TaskResponse> {
  const form = new FormData()
  form.append("type", type)
  form.append("file", file)
  return fetch("/api/task/import", { method: "POST", body: form }).then((r) =>
    parseDto(r, TaskResponseSchema),
  )
}

export function createImportRows(
  type: string,
  rows: Record<string, string>[],
): Promise<TaskResponse> {
  return fetch("/api/task/import-rows", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ type, rows }),
  }).then((r) => parseDto(r, TaskResponseSchema))
}

export function createExportTask(
  type: string,
  params: Record<string, string> = {},
): Promise<TaskResponse> {
  return fetch("/api/task/export", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ type, paramsJson: JSON.stringify(params) }),
  }).then((r) => parseDto(r, TaskResponseSchema))
}

export function getTask(taskCode: string): Promise<TaskResponse> {
  return fetch(`/api/task/${encodeURIComponent(taskCode)}`).then((r) =>
    parseDto(r, TaskResponseSchema),
  )
}

export function getTaskRows(taskCode: string): Promise<TaskRow[]> {
  return fetch(`/api/task/${encodeURIComponent(taskCode)}/rows`).then((r) =>
    parseDto(r, TaskRowSchema.array()),
  )
}

export function listTasks(category?: TaskCategory): Promise<TaskResponse[]> {
  const qs = category ? `?category=${category}` : ""
  return fetch(`/api/task${qs}`).then((r) => parseDto(r, TaskResponseSchema.array()))
}

export function cancelTask(taskCode: string): Promise<TaskResponse> {
  return fetch(`/api/task/${encodeURIComponent(taskCode)}/cancel`, { method: "POST" }).then((r) =>
    parseDto(r, TaskResponseSchema),
  )
}

export function deleteTask(taskCode: string): Promise<void> {
  return fetch(`/api/task/${encodeURIComponent(taskCode)}`, { method: "DELETE" })
    .then((r) => parseDto(r, z.unknown()))
    .then(() => undefined)
}

export function taskResultUrl(taskCode: string): string {
  return `/api/task/${encodeURIComponent(taskCode)}/result`
}

export function taskInputUrl(taskCode: string): string {
  return `/api/task/${encodeURIComponent(taskCode)}/input`
}

/** 拉取导入原始文件并解析为行数据（任务列表预览用）。 */
export async function fetchTaskInput(taskCode: string): Promise<ArrayBuffer> {
  const res = await fetch(taskInputUrl(taskCode))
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
  return fetch(
    `/api/task/datasource?path=${encodeURIComponent(path)}&keyword=${encodeURIComponent(keyword)}&mode=${mode}`,
  ).then((r) => parseDto(r, DatasourceOptionSchema.array()))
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
  return fetch("/api/task/datasource-existence", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ path, values }),
  }).then((r) => parseDto(r, DatasourceExistenceSchema.array()))
}
