// @vitest-environment jsdom
import { PermissionGate, checkPermissions } from "@/components/auth/permission-gate"
import { clearAuthUser, resetAuthForTest, setAuthUser } from "@/lib/auth/auth-store"
import { cleanup, render, screen } from "@testing-library/react"
import { afterEach, describe, expect, it } from "vitest"

describe("PermissionGate", () => {
  afterEach(() => {
    cleanup()
    clearAuthUser()
    resetAuthForTest()
  })

  it("checks single, any, all permissions and ADMIN wildcard correctly", () => {
    const viewer = {
      userCode: "U-V",
      username: "viewer",
      displayName: "Viewer",
      roles: ["VIEWER"],
      permissions: ["goods:sku:read", "task:job:read"],
    }
    const admin = {
      userCode: "U-A",
      username: "admin",
      displayName: "Admin",
      roles: ["ADMIN"],
      permissions: ["*"],
    }

    expect(checkPermissions("goods:sku:read", viewer)).toBe(true)
    expect(checkPermissions("goods:sku:write", viewer)).toBe(false)
    expect(checkPermissions(["goods:sku:read", "goods:sku:write"], viewer, "any")).toBe(true)
    expect(checkPermissions(["task:import:create", "goods:sku:write"], viewer, "all")).toBe(false)
    expect(checkPermissions(["task:import:create", "goods:sku:write"], admin, "all")).toBe(true)
  })

  it("renders children or fallback reactively based on current auth user", () => {
    setAuthUser({
      userCode: "U-V",
      username: "viewer",
      displayName: "Viewer",
      roles: ["VIEWER"],
      permissions: ["goods:sku:read"],
    })

    render(
      <div>
        <PermissionGate permission="goods:sku:write" fallback={<span>无写权限</span>}>
          <button type="button">新建 SKU</button>
        </PermissionGate>
        <PermissionGate permission="goods:sku:read">
          <button type="button">查看 SKU</button>
        </PermissionGate>
      </div>,
    )

    expect(screen.queryByText("新建 SKU")).toBeNull()
    expect(screen.getByText("无写权限")).toBeDefined()
    expect(screen.getByText("查看 SKU")).toBeDefined()
  })
})
