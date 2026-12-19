import { ResponseDto } from "@/lib/schemas/common"
import type { ZodType } from "zod"

export const DEFAULT_UNAUTHORIZED_MESSAGE = "未登录或会话已失效"
export const DEFAULT_FORBIDDEN_MESSAGE = "无权执行此操作"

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

type UnauthorizedHandler = (message: string) => void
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

async function fetchRaw(path: string, init?: RequestInit): Promise<Response> {
  const isFormData = typeof FormData !== "undefined" && init?.body instanceof FormData
  const baseHeaders: Record<string, string> = {}
  if (!isFormData) {
    baseHeaders["Content-Type"] = "application/json"
  }
  if (isWriteMethod(init?.method)) {
    baseHeaders["X-Requested-With"] = "WavesUI"
  }

  try {
    return await fetch(`/api${path}`, {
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
}

function readMessageField(payload: unknown): string | null {
  if (typeof payload === "object" && payload !== null && "message" in payload) {
    const raw = (payload as { message?: unknown }).message
    if (typeof raw === "string" && raw.trim().length > 0) {
      return raw
    }
  }
  return null
}

async function extractErrorMessage(res: Response, fallback: string): Promise<string> {
  try {
    const reader = typeof res.clone === "function" ? res.clone() : res
    const payload = await reader.json()
    return readMessageField(payload) ?? fallback
  } catch {
    return fallback
  }
}

export async function apiFetchRaw(
  path: string,
  init?: RequestInit,
  options?: RequestOptions,
): Promise<Response> {
  const res = await fetchRaw(path, init)
  if (res.status === 401 && !options?.skipAuthRedirect) {
    const msg = await extractErrorMessage(res, DEFAULT_UNAUTHORIZED_MESSAGE)
    unauthorizedHandler?.(msg)
  } else if (res.status === 403) {
    const msg = await extractErrorMessage(res, DEFAULT_FORBIDDEN_MESSAGE)
    forbiddenHandler?.(msg)
  }
  return res
}

async function request<T>(
  path: string,
  schema: ZodType<T>,
  init?: RequestInit,
  options?: RequestOptions,
): Promise<T> {
  const res = await fetchRaw(path, init)

  let json: unknown
  try {
    json = await res.json()
  } catch {
    if (res.status === 401) {
      if (!options?.skipAuthRedirect) {
        unauthorizedHandler?.(DEFAULT_UNAUTHORIZED_MESSAGE)
      }
      throw new ApiError(401, DEFAULT_UNAUTHORIZED_MESSAGE, 401)
    }
    if (res.status === 403) {
      forbiddenHandler?.(DEFAULT_FORBIDDEN_MESSAGE)
      throw new ApiError(403, DEFAULT_FORBIDDEN_MESSAGE, 403)
    }
    throw new ApiError(-1, `后端返回非 JSON 响应（HTTP ${res.status}）`, res.status)
  }

  const parsed = ResponseDto(schema).safeParse(json)
  if (!parsed.success) {
    if (res.status === 401) {
      const msg = readMessageField(json) ?? DEFAULT_UNAUTHORIZED_MESSAGE
      if (!options?.skipAuthRedirect) {
        unauthorizedHandler?.(msg)
      }
      throw new ApiError(401, msg, 401)
    }
    throw new ApiError(-1, `响应结构不匹配契约：${parsed.error.message}`, res.status)
  }

  const dto = parsed.data
  if (dto.code !== 200) {
    if (res.status === 401 && !options?.skipAuthRedirect) {
      unauthorizedHandler?.(dto.message || DEFAULT_UNAUTHORIZED_MESSAGE)
    } else if (res.status === 403) {
      forbiddenHandler?.(dto.message || DEFAULT_FORBIDDEN_MESSAGE)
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

export function apiPatch<T>(
  path: string,
  schema: ZodType<T>,
  body?: unknown,
  options?: RequestOptions,
): Promise<T> {
  return request(
    path,
    schema,
    {
      method: "PATCH",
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
