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

async function request<T>(path: string, schema: ZodType<T>, init?: RequestInit): Promise<T> {
  let res: Response
  try {
    res = await fetch(`/api${path}`, {
      ...init,
      headers: {
        "Content-Type": "application/json",
        ...(init?.headers ?? {}),
      },
    })
  } catch (e) {
    throw new ApiError(-1, `无法连接到后端：${e instanceof Error ? e.message : String(e)}`)
  }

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

  const dto = parsed.data
  if (dto.code !== 200) {
    throw new ApiError(dto.code, dto.message, res.status)
  }
  return dto.data as T
}

export function apiGet<T>(path: string, schema: ZodType<T>): Promise<T> {
  return request(path, schema, { method: "GET" })
}

export function apiPost<T>(path: string, schema: ZodType<T>, body?: unknown): Promise<T> {
  return request(path, schema, {
    method: "POST",
    body: body === undefined ? undefined : JSON.stringify(body),
  })
}

export function apiPut<T>(path: string, schema: ZodType<T>, body?: unknown): Promise<T> {
  return request(path, schema, {
    method: "PUT",
    body: body === undefined ? undefined : JSON.stringify(body),
  })
}

export function apiDelete<T>(path: string, schema: ZodType<T>): Promise<T> {
  return request(path, schema, { method: "DELETE" })
}
