import { apiDelete, apiGet, apiPost, apiPut } from "@/lib/api/client"
import { type Page, pageSchema } from "@/lib/schemas/common"
import {
  type PermissionDomain,
  PermissionDomainSchema,
  type RoleDto,
  RoleSchema,
  type RoleStatus,
  type SessionInfo,
  SessionInfoSchema,
  type UserStatus,
  type UserSummary,
  UserSummarySchema,
} from "@/lib/schemas/iam"
import { z } from "zod"

export interface ListUsersParams {
  keyword?: string
  status?: UserStatus
  page: number
  size: number
}

export function listUsers(params: ListUsersParams): Promise<Page<UserSummary>> {
  const qs = new URLSearchParams({
    page: String(params.page),
    size: String(params.size),
  })
  const trimmed = params.keyword?.trim()
  if (trimmed) {
    qs.set("keyword", trimmed)
  }
  if (params.status) {
    qs.set("status", params.status)
  }
  return apiGet(`/iam/users?${qs.toString()}`, pageSchema(UserSummarySchema))
}

export function createUser(body: {
  username: string
  displayName: string
  password: string
  roleCodes: string[]
}): Promise<UserSummary> {
  return apiPost("/iam/users", UserSummarySchema, body)
}

export function updateUser(userCode: string, body: { displayName: string }): Promise<UserSummary> {
  return apiPut(`/iam/users/${encodeURIComponent(userCode)}`, UserSummarySchema, body)
}

export function updateUserStatus(userCode: string, status: UserStatus): Promise<UserSummary> {
  return apiPut(`/iam/users/${encodeURIComponent(userCode)}/status`, UserSummarySchema, { status })
}

export function resetUserPassword(userCode: string, newPassword: string): Promise<null> {
  return apiPut(`/iam/users/${encodeURIComponent(userCode)}/reset-password`, z.null(), {
    newPassword,
  })
}

export function updateUserRoles(userCode: string, roleCodes: string[]): Promise<UserSummary> {
  return apiPut(`/iam/users/${encodeURIComponent(userCode)}/roles`, UserSummarySchema, {
    roleCodes,
  })
}

export function unlockUserLogin(userCode: string): Promise<null> {
  return apiDelete(`/iam/users/${encodeURIComponent(userCode)}/login-lock`, z.null())
}

export function listUserSessions(userCode: string): Promise<SessionInfo[]> {
  return apiGet(`/iam/users/${encodeURIComponent(userCode)}/sessions`, z.array(SessionInfoSchema))
}

export function kickUserSession(userCode: string, sessionId: string): Promise<null> {
  return apiDelete(
    `/iam/users/${encodeURIComponent(userCode)}/sessions/${encodeURIComponent(sessionId)}`,
    z.null(),
  )
}

export function kickAllUserSessions(userCode: string): Promise<null> {
  return apiDelete(`/iam/users/${encodeURIComponent(userCode)}/sessions`, z.null())
}

export function listRoles(): Promise<RoleDto[]> {
  return apiGet("/iam/roles", z.array(RoleSchema))
}

export function createRole(body: {
  roleCode: string
  roleName: string
  description?: string
  permissionCodes?: string[]
}): Promise<RoleDto> {
  return apiPost("/iam/roles", RoleSchema, {
    roleCode: body.roleCode,
    roleName: body.roleName,
    description: body.description || null,
    permissionCodes: body.permissionCodes ?? [],
  })
}

export function updateRole(
  roleCode: string,
  body: { roleName: string; description?: string; status: RoleStatus },
): Promise<RoleDto> {
  return apiPut(`/iam/roles/${encodeURIComponent(roleCode)}`, RoleSchema, {
    roleName: body.roleName,
    description: body.description || null,
    status: body.status,
  })
}

export function deleteRole(roleCode: string): Promise<null> {
  return apiDelete(`/iam/roles/${encodeURIComponent(roleCode)}`, z.null())
}

export function updateRolePermissions(
  roleCode: string,
  permissionCodes: string[],
): Promise<RoleDto> {
  return apiPut(`/iam/roles/${encodeURIComponent(roleCode)}/permissions`, RoleSchema, {
    permissionCodes,
  })
}

export function listPermissionsTree(): Promise<PermissionDomain[]> {
  return apiGet("/iam/permissions", z.array(PermissionDomainSchema))
}
