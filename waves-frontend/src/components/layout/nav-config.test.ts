import { filterNavSections, navSections } from "@/components/layout/nav-config"
import { describe, expect, it } from "vitest"

describe("filterNavSections", () => {
  it("shows all sections to ADMIN and filters permitted menus cleanly for custom roles", () => {
    const admin = {
      userCode: "U-ADMIN",
      username: "admin",
      displayName: "Admin",
      roles: ["ADMIN"],
      permissions: ["*"],
    }
    const allFiltered = filterNavSections(navSections, admin)
    expect(allFiltered).toHaveLength(navSections.length)

    const goodsOnly = {
      userCode: "U-G",
      username: "goods_viewer",
      displayName: "商品查看",
      roles: ["CUSTOM"],
      permissions: ["goods:sku:read", "task:job:read"],
    }
    const customFiltered = filterNavSections(navSections, goodsOnly)
    expect(customFiltered.map((s) => s.title)).toEqual(["商品与订单", "系统工具"])
    expect(customFiltered[0]?.groups.map((g) => g.label)).toEqual(["商品"])
    expect(customFiltered[0]?.groups[0]?.children.map((c) => c.label)).toEqual(["SKU"])
  })

  it("returns empty list for unauthenticated users and narrows permitted menus by search query", () => {
    expect(filterNavSections(navSections, null)).toEqual([])

    const op = {
      userCode: "U-OP",
      username: "operator",
      displayName: "Op",
      roles: ["OPERATOR"],
      permissions: ["goods:sku:read", "purchase:order:read"],
    }
    const searched = filterNavSections(navSections, op, "采购")
    expect(searched.map((s) => s.title)).toEqual(["仓储与供应链"])
    expect(searched[0]?.groups.map((g) => g.label)).toEqual(["采购"])
    expect(searched[0]?.groups[0]?.children.map((c) => c.label)).toEqual(["采购单"])
  })
})
