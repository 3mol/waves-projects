import {
  CreateRoleFormSchema,
  PermissionDomainSchema,
  ResetPasswordFormSchema,
  RoleSchema,
  SessionInfoSchema,
  UserSummarySchema,
} from "@/lib/schemas/iam"
import { describe, expect, it } from "vitest"

describe("IAM schemas", () => {
  it("parses valid DTOs and enforces .strict() against unexpected fields", () => {
    const validUser = {
      userCode: "U-ADMIN",
      username: "admin",
      displayName: "系统管理员",
      status: "ACTIVE",
      roleCodes: ["ADMIN"],
      loginLocked: false,
      lastLoginAt: "2026-11-27T20:00:00",
      createdAt: "2026-11-27T18:00:00",
      updatedAt: "2026-11-27T20:00:00",
    }
    expect(UserSummarySchema.safeParse(validUser).success).toBe(true)
    expect(UserSummarySchema.safeParse({ ...validUser, passwordHash: "leak" }).success).toBe(false)

    const validSession = {
      sessionId: "sess-123",
      loginAt: 1732700000000,
      lastActiveAt: 1732700100000,
      maxExpireAt: 1733300000000,
      ip: "127.0.0.1",
      userAgent: "Mozilla/5.0",
      current: true,
    }
    expect(SessionInfoSchema.safeParse(validSession).success).toBe(true)
    expect(SessionInfoSchema.safeParse({ ...validSession, extra: 1 }).success).toBe(false)

    const validRole = {
      roleCode: "ADMIN",
      roleName: "超级管理员",
      description: "拥有全部权限",
      builtIn: true,
      status: "ACTIVE",
      permissionCodes: ["*"],
      createdAt: "2026-11-27T18:00:00",
      updatedAt: "2026-11-27T20:00:00",
    }
    expect(RoleSchema.safeParse(validRole).success).toBe(true)
    expect(RoleSchema.safeParse({ ...validRole, unknownField: true }).success).toBe(false)

    const validDomain = {
      domain: "goods",
      groups: [
        {
          group: "商品管理",
          permissions: [
            {
              code: "goods:sku:read",
              displayName: "查看 SKU",
              domain: "goods",
              group: "商品管理",
              sourceService: "waves-goods",
              status: "ACTIVE",
            },
          ],
        },
      ],
    }
    expect(PermissionDomainSchema.safeParse(validDomain).success).toBe(true)
    expect(PermissionDomainSchema.safeParse({ ...validDomain, extra: "x" }).success).toBe(false)
  })

  it("validates form schemas cleanly", () => {
    const roleParsed = CreateRoleFormSchema.parse({
      roleCode: " warehouse_ops ",
      roleName: "仓储运营",
      description: "仓库操作",
    })
    expect(roleParsed.roleCode).toBe("WAREHOUSE_OPS")

    const mismatch = ResetPasswordFormSchema.safeParse({
      newPassword: "Password123",
      confirmPassword: "Password999",
    })
    expect(mismatch.success).toBe(false)
  })
})
