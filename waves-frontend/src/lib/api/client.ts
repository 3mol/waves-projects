import { ResponseDto } from "@/lib/schemas/common"
import type { ZodType } from "zod"

export class ApiError extends Error {
  code: number
  httpStatus?: number

  constructor(code: number, message: string, httpStatus?: number) {
    super(message)
    this.name = "ApiError"
    this.code = code
    this.httpStatus = httpStatus
  }
}

export interface RequestOptions {
  skipAuthRedirect?: boolean
}

type UnauthorizedHandler = () => void
type ForbiddenHandler = (message: string) => void

let unauthorizedHandler: UnauthorizedHandler | null = null
let forbiddenHandler: ForbiddenHandler | null = null

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null) {
  unauthorizedHandler = handler
}

export function setForbiddenHandler(handler: ForbiddenHandler | null) {
  forbiddenHandler = handler
}

function isWriteMethod(method?: string): boolean {
  const normalized = (method ?? "GET").toUpperCase()
  return normalized !== "GET" && normalized !== "HEAD" && normalized !== "OPTIONS"
}

export async function apiFetchRaw(
  path: string,
  init?: RequestInit,
  options?: RequestOptions,
): Promise<Response> {
  const isFormData = typeof FormData !== "undefined" && init?.body instanceof FormData
  const baseHeaders: Record<string, string> = {}
  if (!isFormData) {
    baseHeaders["Content-Type"] = "application/json"
  }
  if (isWriteMethod(init?.method)) {
    baseHeaders["X-Requested-With"] = "WavesUI"
  }

  let res: Response
  try {
    res = await fetch(`/api${path}`, {
      credentials: "same-origin",
      ...init,
      headers: {
        ...baseHeaders,
        ...(init?.headers ?? {}),
      },
    })
  } catch (e) {
    throw new ApiError(-1, `无法连接到后端：${e instanceof Error ? e.message : String(e)}`)
  }

  if (res.status === 401 && !options?.skipAuthRedirect) {
    unauthorizedHandler?.()
  }

  return res
}

async function request<T>(
  path: string,
  schema: ZodType<T>,
  init?: RequestInit,
  options?: RequestOptions,
): Promise<T> {
  const res = await apiFetchRaw(path, init, options)

  let json: unknown
  try {
    json = await res.json()
  } catch {
    if (res.status === 403) {
      const msg = "无权执行此操作"
      forbiddenHandler?.(msg)
      throw new ApiError(403, msg, 403)
    }
    throw new ApiError(-1, `后端返回非 JSON 响应（HTTP ${res.status}）`, res.status)
  }

  const parsed = ResponseDto(schema).safeParse(json)
  if (!parsed.success) {
    throw new ApiError(-1, `响应结构不匹配契约：${parsed.error.message}`, res.status)
  }

  const dto = parsed.data
  if (dto.code !== 200) {
    if (res.status === 403) {
      forbiddenHandler?.(dto.message)
    }
    throw new ApiError(dto.code, dto.message, res.status)
  }
  return dto.data as T
}

export function apiGet<T>(path: string, schema: ZodType<T>, options?: RequestOptions): Promise<T> {
  return request(path, schema, { method: "GET" }, options)
}

export function apiPost<T>(
  path: string,
  schema: ZodType<T>,
  body?: unknown,
  options?: RequestOptions,
): Promise<T> {
  return request(
    path,
    schema,
    {
      method: "POST",
      body: body === undefined ? undefined : JSON.stringify(body),
    },
    options,
  )
}

export function apiPostFormData<T>(
  path: string,
  schema: ZodType<T>,
  formData: FormData,
  options?: RequestOptions,
): Promise<T> {
  return request(
    path,
    schema,
    {
      method: "POST",
      body: formData,
    },
    options,
  )
}

export function apiPut<T>(
  path: string,
  schema: ZodType<T>,
  body?: unknown,
  options?: RequestOptions,
): Promise<T> {
  return request(
    path,
    schema,
    {
      method: "PUT",
      body: body === undefined ? undefined : JSON.stringify(body),
    },
    options,
  )
}

export function apiDelete<T>(
  path: string,
  schema: ZodType<T>,
  options?: RequestOptions,
): Promise<T> {
  return request(path, schema, { method: "DELETE" }, options)
}
