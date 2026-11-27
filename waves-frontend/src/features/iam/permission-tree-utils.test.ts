import {
  collectPermissionCodes,
  filterPermissionTree,
  getDomainLabel,
  getSelectionState,
  togglePermissionCodes,
} from "@/features/iam/permission-tree-utils"
import type { PermissionDomain } from "@/lib/schemas/iam"
import { describe, expect, it } from "vitest"

const SAMPLE_TREE: PermissionDomain[] = [
  {
    domain: "goods",
    groups: [
      {
        group: "商品主数据",
        permissions: [
          {
            code: "goods:sku:read",
            displayName: "查看 SKU",
            domain: "goods",
            group: "商品主数据",
            sourceService: "waves-goods",
            status: "ACTIVE",
          },
          {
            code: "goods:sku:write",
            displayName: "维护 SKU",
            domain: "goods",
            group: "商品主数据",
            sourceService: "waves-goods",
            status: "ACTIVE",
          },
        ],
      },
    ],
  },
  {
    domain: "analytics",
    groups: [
      {
        group: "报表中心",
        permissions: [
          {
            code: "analytics:report:read",
            displayName: "查看经营报表",
            domain: "analytics",
            group: "报表中心",
            sourceService: "waves-stats",
            status: "ACTIVE",
          },
        ],
      },
    ],
  },
]

describe("permission-tree-utils", () => {
  it("resolves known domain labels and falls back to raw code for future services", () => {
    expect(getDomainLabel("goods")).toBe("商品中心")
    expect(getDomainLabel("iam")).toBe("系统权限")
    expect(getDomainLabel("analytics")).toBe("analytics")
  })

  it("filters permission tree by displayName, code, domain label, or sourceService", () => {
    expect(collectPermissionCodes(SAMPLE_TREE)).toEqual([
      "goods:sku:read",
      "goods:sku:write",
      "analytics:report:read",
    ])
    expect(filterPermissionTree(SAMPLE_TREE, "商品中心")).toHaveLength(1)
    expect(filterPermissionTree(SAMPLE_TREE, "SKU:WRITE")).toHaveLength(1)
    expect(filterPermissionTree(SAMPLE_TREE, "waves-stats")[0]?.domain).toBe("analytics")
    expect(filterPermissionTree(SAMPLE_TREE, "不存在")).toEqual([])
  })

  it("computes tri-state selection and toggles code batches", () => {
    const empty = new Set<string>()
    expect(getSelectionState(["goods:sku:read", "goods:sku:write"], empty)).toBe(false)

    const partial = togglePermissionCodes(empty, ["goods:sku:read"], true)
    expect(getSelectionState(["goods:sku:read", "goods:sku:write"], partial)).toBe("indeterminate")

    const full = togglePermissionCodes(partial, ["goods:sku:write"], true)
    expect(getSelectionState(["goods:sku:read", "goods:sku:write"], full)).toBe(true)

    const cleared = togglePermissionCodes(full, ["goods:sku:read", "goods:sku:write"], false)
    expect(cleared.size).toBe(0)
  })
})
