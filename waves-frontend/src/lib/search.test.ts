import { paginationSearchSchema } from "@/lib/search"
import { describe, expect, it } from "vitest"

describe("paginationSearchSchema（分页 search params 契约）", () => {
  it("空对象合法：URL 不带参数时保持干净，默认值由 usePagedQuery 兜底", () => {
    expect(paginationSearchSchema.parse({})).toEqual({})
  })

  it("解析 page/size", () => {
    expect(paginationSearchSchema.parse({ page: 2, size: 50 })).toEqual({
      page: 2,
      size: 50,
    })
  })

  it("拒绝非法值：负页码 / 非整数 / 超上限 size", () => {
    expect(paginationSearchSchema.safeParse({ page: -1 }).success).toBe(false)
    expect(paginationSearchSchema.safeParse({ page: 1.5 }).success).toBe(false)
    expect(paginationSearchSchema.safeParse({ size: 0 }).success).toBe(false)
    expect(paginationSearchSchema.safeParse({ size: 201 }).success).toBe(false)
  })
})
