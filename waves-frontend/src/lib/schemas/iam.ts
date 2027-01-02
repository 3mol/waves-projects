import { z } from "zod"

export const UserStatusSchema = z.enum(["ACTIVE", "DISABLED"])
export type UserStatus = z.infer<typeof UserStatusSchema>
export const UserStatusLabels: Record<UserStatus, string> = {
  ACTIVE: "启用",
  DISABLED: "禁用",
}

export const RoleStatusSchema = z.enum(["ACTIVE", "DISABLED"])
export type RoleStatus = z.infer<typeof RoleStatusSchema>
export const RoleStatusLabels: Record<RoleStatus, string> = {
  ACTIVE: "启用",
  DISABLED: "禁用",
}

export const PermissionStatusSchema = z.enum(["ACTIVE", "DEPRECATED"])
export type PermissionStatus = z.infer<typeof PermissionStatusSchema>
export const PermissionStatusLabels: Record<PermissionStatus, string> = {
  ACTIVE: "生效中",
  DEPRECATED: "已废弃",
}

export const UserSummarySchema = z
  .object({
    userCode: z.string(),
    username: z.string(),
    displayName: z.string(),
    status: UserStatusSchema,
    roleCodes: z.array(z.string()),
    loginLocked: z.boolean(),
    lastLoginAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type UserSummary = z.infer<typeof UserSummarySchema>

export const SessionInfoSchema = z
  .object({
    sessionId: z.string(),
    loginAt: z.number(),
    lastActiveAt: z.number(),
    maxExpireAt: z.number(),
    ip: z.string().nullable(),
    userAgent: z.string().nullable(),
    current: z.boolean(),
  })
  .strict()
export type SessionInfo = z.infer<typeof SessionInfoSchema>

export const RoleSchema = z
  .object({
    roleCode: z.string(),
    roleName: z.string(),
    description: z.string().nullable(),
    builtIn: z.boolean(),
    status: RoleStatusSchema,
    permissionCodes: z.array(z.string()),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type RoleDto = z.infer<typeof RoleSchema>

export const PermissionNodeSchema = z
  .object({
    code: z.string(),
    displayName: z.string(),
    domain: z.string(),
    group: z.string(),
    sourceService: z.string(),
    status: PermissionStatusSchema,
  })
  .strict()
export type PermissionNode = z.infer<typeof PermissionNodeSchema>

export const PermissionGroupSchema = z
  .object({
    group: z.string(),
    permissions: z.array(PermissionNodeSchema),
  })
  .strict()
export type PermissionGroup = z.infer<typeof PermissionGroupSchema>

export const PermissionDomainSchema = z
  .object({
    domain: z.string(),
    groups: z.array(PermissionGroupSchema),
  })
  .strict()
export type PermissionDomain = z.infer<typeof PermissionDomainSchema>

export const CreateUserFormSchema = z.object({
  username: z.string().trim().min(2, "用户名至少 2 个字符").max(64, "用户名不能超过 64 个字符"),
  displayName: z.string().trim().min(1, "请输入显示名称").max(128, "显示名称不能超过 128 个字符"),
  password: z.string().min(6, "初始密码至少 6 位").max(128, "初始密码不能超过 128 位"),
  roleCodes: z.array(z.string()),
})

export const UpdateUserFormSchema = z.object({
  displayName: z.string().trim().min(1, "请输入显示名称").max(128, "显示名称不能超过 128 个字符"),
})

export const ResetPasswordFormSchema = z
  .object({
    newPassword: z.string().min(6, "新密码至少 6 位").max(128, "新密码不能超过 128 位"),
    confirmPassword: z.string().min(1, "请再次输入新密码"),
  })
  .refine((v) => v.newPassword === v.confirmPassword, {
    message: "两次输入的新密码不一致",
    path: ["confirmPassword"],
  })

export const CreateRoleFormSchema = z.object({
  roleCode: z
    .string()
    .trim()
    .toUpperCase()
    .min(2, "角色编码至少 2 个字符")
    .max(64, "角色编码不能超过 64 个字符"),
  roleName: z.string().trim().min(1, "请输入角色名称").max(128, "角色名称不能超过 128 个字符"),
  description: z.string().trim().max(256, "描述不能超过 256 个字符").optional(),
})

export const UpdateRoleFormSchema = z.object({
  roleName: z.string().trim().min(1, "请输入角色名称").max(128, "角色名称不能超过 128 个字符"),
  description: z.string().trim().max(256, "描述不能超过 256 个字符").optional(),
  status: RoleStatusSchema,
})
