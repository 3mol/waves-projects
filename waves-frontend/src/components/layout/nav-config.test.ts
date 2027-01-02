import {
  filterNavSections,
  findFirstPermittedRoute,
  navSections,
} from "@/components/layout/nav-config"
import { describe, expect, it } from "vitest"

describe("filterNavSections & findFirstPermittedRoute", () => {
  it("shows all sections including 权限与账号 to ADMIN and filters cleanly for custom roles", () => {
    const admin = {
      userCode: "U-ADMIN",
      username: "admin",
      displayName: "Admin",
      roles: ["ADMIN"],
      permissions: ["*"],
    }
    const allFiltered = filterNavSections(navSections, admin)
    expect(allFiltered).toHaveLength(navSections.length)
    const adminSystemSection = allFiltered.find((s) => s.title === "系统工具")
    expect(adminSystemSection?.groups.map((g) => g.label)).toEqual([
      "任务",
      "基础数据",
      "权限与账号",
      "系统运维",
    ])
    expect(findFirstPermittedRoute(admin)).toBe("/dashboard")

    const dashboardOnly = {
      userCode: "U-DASH",
      username: "boss",
      displayName: "经营查看",
      roles: ["CUSTOM"],
      permissions: ["stats:dashboard:read"],
    }
    expect(findFirstPermittedRoute(dashboardOnly)).toBe("/dashboard")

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
    expect(customFiltered[1]?.groups.map((g) => g.label)).toEqual(["任务"])
    expect(findFirstPermittedRoute(goodsOnly)).toBe("/goods/skus")

    const iamUsersOnly = {
      userCode: "U-IAM",
      username: "iam_user_mgr",
      displayName: "用户专员",
      roles: ["USER_ADMIN"],
      permissions: ["iam:user:read"],
    }
    const iamFiltered = filterNavSections(navSections, iamUsersOnly)
    expect(iamFiltered.map((s) => s.title)).toEqual(["系统工具"])
    expect(iamFiltered[0]?.groups.map((g) => g.label)).toEqual(["权限与账号"])
    expect(iamFiltered[0]?.groups[0]?.children.map((c) => c.to)).toEqual(["/system/users"])
    expect(findFirstPermittedRoute(iamUsersOnly)).toBe("/system/users")

    const channelOnly = {
      userCode: "U-CH",
      username: "channel_viewer",
      displayName: "渠道库存查看",
      roles: ["CUSTOM"],
      permissions: ["inventory:channel:read"],
    }
    const chFiltered = filterNavSections(navSections, channelOnly)
    expect(chFiltered[0]?.groups[0]?.children.map((c) => c.to)).toEqual([
      "/inventory/channel-stock",
    ])
    expect(findFirstPermittedRoute(channelOnly)).toBe("/inventory/channel-stock")

    const financeViewer = {
      userCode: "U-FIN",
      username: "finance_viewer",
      displayName: "财务查看",
      roles: ["FINANCE"],
      permissions: [
        "inventory:cost:read",
        "settlement:reconciliation:read",
        "settlement:credit_term:read",
        "base:exchange_rate:read",
      ],
    }
    const finRoutes = filterNavSections(navSections, financeViewer).flatMap((s) =>
      s.groups.flatMap((g) => g.children.map((c) => c.to)),
    )
    expect(finRoutes).toEqual([
      "/inventory/cost-ledger",
      "/settlements/reconciliations",
      "/settlements/credit-terms",
      "/base/exchange-rates",
    ])

    const sourcingViewer = {
      userCode: "U-SRC",
      username: "sourcing_viewer",
      displayName: "采集查看",
      roles: ["CUSTOM"],
      permissions: ["goods:sourcing:read"],
    }
    const sourcingRoutes = filterNavSections(navSections, sourcingViewer).flatMap((s) =>
      s.groups.flatMap((g) => g.children.map((c) => c.to)),
    )
    expect(sourcingRoutes).toEqual(["/goods/sourcing"])
    expect(findFirstPermittedRoute(sourcingViewer)).toBe("/goods/sourcing")
  })

  it("returns empty list and /403 fallback for unauthenticated or zero-permission users", () => {
    expect(filterNavSections(navSections, null)).toEqual([])
    expect(findFirstPermittedRoute(null)).toBe("/403")
    expect(
      findFirstPermittedRoute({
        userCode: "U-NONE",
        username: "nobody",
        displayName: "无权限",
        roles: [],
        permissions: [],
      }),
    ).toBe("/403")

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
    expect(searched[0]?.groups[0]?.children.map((c) => c.label)).toEqual(["采购草稿池", "采购单"])

    expect(filterNavSections(navSections, op, "死信")).toEqual([])

    const assetViewer = {
      userCode: "U-ASSET",
      username: "asset_viewer",
      displayName: "素材查看",
      roles: ["CUSTOM"],
      permissions: ["base:asset:read"],
    }
    const assetRoutes = filterNavSections(navSections, assetViewer).flatMap((s) =>
      s.groups.flatMap((g) => g.children.map((c) => c.to)),
    )
    expect(assetRoutes).toEqual(["/base/assets"])
  })
})
