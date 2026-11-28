import {
  AuthUserSchema,
  ChangePasswordSchema,
  LoginFormSchema,
  LoginResponseSchema,
} from "@/lib/schemas/auth"
import { describe, expect, it } from "vitest"

const authUserPayload = {
  userCode: "U-001",
  username: "admin",
  displayName: "管理员",
  roles: ["ADMIN"],
  permissions: ["goods:read", "goods:write"],
}

const loginPayload = {
  token: "jwt-token",
  expiresIn: 3600,
  user: authUserPayload,
}

describe("auth 域响应契约", () => {
  it("AuthUserSchema 解析真实形状（角色与权限数组）", () => {
    expect(AuthUserSchema.parse(authUserPayload)).toEqual(authUserPayload)
  })

  it("AuthUserSchema.strict()：后端新增字段立刻暴露而非静默丢弃", () => {
    expect(AuthUserSchema.safeParse({ ...authUserPayload, newBackendField: 1 }).success).toBe(false)
  })

  it("AuthUserSchema：缺 roles 字段与 roles 类型漂移均被拒绝", () => {
    const { roles: _roles, ...missingRoles } = authUserPayload
    const missing = AuthUserSchema.safeParse(missingRoles)
    expect(missing.success).toBe(false)
    if (!missing.success) {
      expect(missing.error.issues[0]?.path).toContain("roles")
    }

    const drifted = AuthUserSchema.safeParse({ ...authUserPayload, roles: "ADMIN" })
    expect(drifted.success).toBe(false)
    if (!drifted.success) {
      expect(drifted.error.issues[0]?.path).toContain("roles")
    }
  })

  it("LoginResponseSchema 解析真实形状（嵌套用户）", () => {
    expect(LoginResponseSchema.parse(loginPayload)).toEqual(loginPayload)
  })

  it("LoginResponseSchema：expiresIn 类型漂移与嵌套 user 的 strict 语义均生效", () => {
    const drifted = LoginResponseSchema.safeParse({ ...loginPayload, expiresIn: "3600" })
    expect(drifted.success).toBe(false)
    if (!drifted.success) {
      expect(drifted.error.issues[0]?.path).toContain("expiresIn")
    }

    const nestedDrift = LoginResponseSchema.safeParse({
      ...loginPayload,
      user: { ...authUserPayload, extra: true },
    })
    expect(nestedDrift.success).toBe(false)
  })

  it("LoginResponseSchema.strict()：顶层多余字段拒收", () => {
    expect(LoginResponseSchema.safeParse({ ...loginPayload, refreshToken: "x" }).success).toBe(
      false,
    )
  })
})

describe("auth 表单校验", () => {
  it("LoginFormSchema：合法输入通过且 username 做 trim 归一", () => {
    const parsed = LoginFormSchema.parse({ username: "  admin  ", password: "secret" })
    expect(parsed.username).toBe("admin")
    expect(parsed.password).toBe("secret")
  })

  it("LoginFormSchema：空用户名（含纯空白）报「请输入用户名」，错误定位到 username", () => {
    const parsed = LoginFormSchema.safeParse({ username: "   ", password: "secret" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      const issue = parsed.error.issues.find((i) => i.path[0] === "username")
      expect(issue?.message).toBe("请输入用户名")
    }
  })

  it("LoginFormSchema：空密码报「请输入密码」", () => {
    const parsed = LoginFormSchema.safeParse({ username: "admin", password: "" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      const issue = parsed.error.issues.find((i) => i.path[0] === "password")
      expect(issue?.message).toBe("请输入密码")
    }
  })

  it("ChangePasswordSchema：合法输入通过", () => {
    const parsed = ChangePasswordSchema.safeParse({
      oldPassword: "old-pass",
      newPassword: "new-pass-123",
      confirmPassword: "new-pass-123",
    })
    expect(parsed.success).toBe(true)
  })

  it("ChangePasswordSchema：两次新密码不一致时错误定位到 confirmPassword", () => {
    const parsed = ChangePasswordSchema.safeParse({
      oldPassword: "old-pass",
      newPassword: "new-pass-123",
      confirmPassword: "different",
    })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      const issue = parsed.error.issues.find((i) => i.path[0] === "confirmPassword")
      expect(issue?.message).toBe("两次输入的新密码不一致")
    }
  })

  it("ChangePasswordSchema：新密码短于 6 位报长度提示", () => {
    const parsed = ChangePasswordSchema.safeParse({
      oldPassword: "old-pass",
      newPassword: "12345",
      confirmPassword: "12345",
    })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      const issue = parsed.error.issues.find((i) => i.path[0] === "newPassword")
      expect(issue?.message).toBe("新密码至少需要 6 位")
    }
  })

  it("ChangePasswordSchema：原密码为空报「请输入原密码」", () => {
    const parsed = ChangePasswordSchema.safeParse({
      oldPassword: "",
      newPassword: "new-pass-123",
      confirmPassword: "new-pass-123",
    })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      const issue = parsed.error.issues.find((i) => i.path[0] === "oldPassword")
      expect(issue?.message).toBe("请输入原密码")
    }
  })
})
