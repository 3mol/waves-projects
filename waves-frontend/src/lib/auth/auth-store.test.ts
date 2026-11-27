import * as authApi from "@/lib/api/auth"
import { ApiError } from "@/lib/api/client"
import {
  clearAuthUser,
  consumePendingAuthNotice,
  getAuthState,
  getLastAuthError,
  hasPermission,
  hasRole,
  initAuth,
  resetAuthForTest,
  setAuthUser,
  setPendingAuthNotice,
} from "@/lib/auth/auth-store"
import type { AuthUser } from "@/lib/schemas/auth"
import { afterEach, describe, expect, it, vi } from "vitest"

const operatorUser: AuthUser = {
  userCode: "U-OP",
  username: "operator",
  displayName: "业务操作员",
  roles: ["OPERATOR"],
  permissions: ["goods:sku:read", "goods:sku:write"],
}

const adminUser: AuthUser = {
  userCode: "U-ADMIN",
  username: "admin",
  displayName: "系统管理员",
  roles: ["ADMIN"],
  permissions: ["*"],
}

afterEach(() => {
  vi.restoreAllMocks()
  resetAuthForTest()
})

describe("auth-store 会话与权限辅助", () => {
  it("initAuth 并发调用去重为单次请求并保持登录态", async () => {
    const spy = vi.spyOn(authApi, "fetchMe").mockResolvedValue(operatorUser)

    const [u1, u2] = await Promise.all([initAuth(), initAuth()])
    expect(spy).toHaveBeenCalledTimes(1)
    expect(u1).toEqual(operatorUser)
    expect(u2).toEqual(operatorUser)
    expect(getAuthState().initialized).toBe(true)
    expect(getAuthState().user).toEqual(operatorUser)
    expect(getLastAuthError()).toBeNull()
  })

  it("initAuth 遇到 401 时记录错误文案并支持一次性登录提示消费", async () => {
    vi.spyOn(authApi, "fetchMe").mockRejectedValue(new ApiError(401, "未登录或会话已失效", 401))

    const user = await initAuth()
    expect(user).toBeNull()
    expect(getLastAuthError()).toBe("未登录或会话已失效")

    setPendingAuthNotice(getLastAuthError() ?? "未登录或会话已失效")
    expect(consumePendingAuthNotice()).toBe("未登录或会话已失效")
    expect(consumePendingAuthNotice()).toBeNull()
  })

  it("setAuthUser 与 clearAuthUser 正确维护状态", () => {
    setAuthUser(operatorUser)
    expect(getAuthState().user?.username).toBe("operator")
    clearAuthUser()
    expect(getAuthState().initialized).toBe(true)
    expect(getAuthState().user).toBeNull()
  })

  it("hasPermission 支持 ADMIN 通配与精确权限校验", () => {
    expect(hasPermission("goods:sku:read", null)).toBe(false)
    expect(hasPermission("goods:sku:read", operatorUser)).toBe(true)
    expect(hasPermission("iam:user:write", operatorUser)).toBe(false)
    expect(hasRole("OPERATOR", operatorUser)).toBe(true)

    expect(hasPermission("iam:user:write", adminUser)).toBe(true)
    expect(hasPermission("anything:at:all", adminUser)).toBe(true)
  })
})
