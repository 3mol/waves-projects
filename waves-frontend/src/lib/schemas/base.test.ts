import {
  DictItemResponseSchema,
  DictOptionResponseSchema,
  DictTypePageSchema,
  DictTypeResponseSchema,
  DictValidationResponseSchema,
  ShopPageSchema,
  ShopResponseSchema,
} from "@/lib/schemas/base"
import { describe, expect, it } from "vitest"

describe("base 数据字典 Zod Schema", () => {
  it("DictTypeResponseSchema 解析合法字典类型并拒绝多余字段", () => {
    const valid = {
      id: 1,
      code: "COUNTRY_CODE",
      name: "国家/地区二字码",
      description: "ISO 3166-1 alpha-2",
      builtIn: true,
      status: 1,
    }
    expect(DictTypeResponseSchema.parse(valid)).toEqual(valid)
    expect(() => DictTypeResponseSchema.parse({ ...valid, unexpected: true })).toThrow()
  })

  it("DictTypePageSchema 解析分页结构", () => {
    const page = {
      content: [
        {
          id: 1,
          code: "WAREHOUSE_REGION",
          name: "仓库区域",
          description: "",
          builtIn: true,
          status: 1,
        },
      ],
      total: 1,
      page: 0,
      size: 20,
    }
    expect(DictTypePageSchema.parse(page).total).toBe(1)
  })

  it("DictItemResponseSchema / DictOptionResponseSchema / DictValidationResponseSchema 校验通过", () => {
    const item = {
      id: 2,
      dictTypeCode: "COUNTRY_CODE",
      itemCode: "US",
      itemLabel: "美国",
      sortOrder: 20,
      extraJson: null,
      status: 1,
    }
    expect(DictItemResponseSchema.parse(item)).toEqual(item)
    expect(DictOptionResponseSchema.parse({ code: "US", label: "美国" })).toEqual({
      code: "US",
      label: "美国",
    })
    expect(
      DictValidationResponseSchema.parse({
        typeCode: "COUNTRY_CODE",
        valid: false,
        invalidCodes: ["ZZ"],
      }),
    ).toEqual({
      typeCode: "COUNTRY_CODE",
      valid: false,
      invalidCodes: ["ZZ"],
    })
  })
})

describe("base 店铺主数据 Zod Schema", () => {
  it("ShopResponseSchema 与 ShopPageSchema 解析合法店铺并拒绝多余字段", () => {
    const shop = {
      id: 1,
      shopCode: "AMZ-US-01",
      shopName: "Amazon 美国主店",
      salesPlatform: "AMAZON",
      countryCode: "US",
      status: 1,
      platformConfigJson: null,
    }
    expect(ShopResponseSchema.parse(shop)).toEqual(shop)
    expect(() => ShopResponseSchema.parse({ ...shop, extra: 1 })).toThrow()
    expect(ShopPageSchema.parse({ content: [shop], total: 1, page: 0, size: 20 }).total).toBe(1)
  })
})
