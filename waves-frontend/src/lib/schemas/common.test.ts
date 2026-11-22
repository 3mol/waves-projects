import {
  PackageStatusLabels,
  PackageStatusSchema,
  ResponseDto,
  StatusStatsSchema,
  pageSchema,
} from "@/lib/schemas/common"
import { describe, expect, it } from "vitest"
import { z } from "zod"

describe("ResponseDto 包装 schema", () => {
  it("解析 code/message/data 三段结构", () => {
    const dto = { code: 200, message: "ok", data: { id: 1 } }
    expect(ResponseDto(z.object({ id: z.number() })).parse(dto)).toEqual(dto)
  })

  it("data 结构不匹配时解析失败（防后端改/删字段）", () => {
    const parsed = ResponseDto(z.object({ id: z.number() })).safeParse({
      code: 200,
      message: "ok",
      data: { id: "not-a-number" },
    })
    expect(parsed.success).toBe(false)
  })

  it("data 允许为 null：后端业务错误响应（data 恒为 null）可被解析", () => {
    const parsed = ResponseDto(z.object({ id: z.number() })).parse({
      code: 1001,
      message: "分类不存在",
      data: null,
    })
    expect(parsed.code).toBe(1001)
    expect(parsed.data).toBeNull()
  })

  it("包装本身不 strict：多余字段被 strip 而非报错", () => {
    const result = ResponseDto(z.object({ id: z.number() })).parse({
      code: 200,
      message: "ok",
      data: { id: 1 },
      extra: "ignored",
    })
    expect(result).toEqual({ code: 200, message: "ok", data: { id: 1 } })
  })
})

describe("pageSchema 分页包装", () => {
  const page = pageSchema(z.object({ code: z.string() }))

  it("解析 content/total/page/size", () => {
    const payload = {
      content: [{ code: "A" }, { code: "B" }],
      total: 2,
      page: 0,
      size: 20,
    }
    expect(page.parse(payload)).toEqual(payload)
  })

  it("content 元素结构不匹配时解析失败", () => {
    expect(page.safeParse({ content: [{ code: 1 }], total: 1, page: 0, size: 20 }).success).toBe(
      false,
    )
  })
})

describe("StatusStatsSchema & PackageStatusSchema", () => {
  it("解析 StatusStats 并以 strict 模式拒绝多余字段", () => {
    const valid = {
      total: 4,
      byStatus: { PROCESSING: 1, CONFIRMED: 3 },
      extra: { manual: 2 },
    }
    expect(StatusStatsSchema.parse(valid)).toEqual(valid)
    expect(StatusStatsSchema.safeParse({ ...valid, unexpected: 1 }).success).toBe(false)
  })

  it("PackageStatusSchema 包含 CANCELLED 枚举值", () => {
    expect(PackageStatusSchema.parse("CANCELLED")).toBe("CANCELLED")
    expect(PackageStatusLabels.CANCELLED).toBe("已取消")
  })
})
