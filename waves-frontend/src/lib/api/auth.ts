import { apiGet, apiPost, apiPut } from "@/lib/api/client"
import {
  type AuthUser,
  AuthUserSchema,
  type LoginResponse,
  LoginResponseSchema,
} from "@/lib/schemas/auth"
import { z } from "zod"

export function login(username: string, password: string): Promise<LoginResponse> {
  return apiPost(
    "/auth/login",
    LoginResponseSchema,
    { username, password },
    { skipAuthRedirect: true },
  )
}

export function logout(): Promise<null> {
  return apiPost("/auth/logout", z.null(), undefined, { skipAuthRedirect: true })
}

export function fetchMe(skipAuthRedirect = false): Promise<AuthUser> {
  return apiGet("/auth/me", AuthUserSchema, { skipAuthRedirect })
}

export function changePassword(oldPassword: string, newPassword: string): Promise<null> {
  return apiPut("/auth/password", z.null(), { oldPassword, newPassword })
}
