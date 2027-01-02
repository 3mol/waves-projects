import {
  GoodsListSchema,
  GoodsPageSchema,
  GoodsResponseSchema,
  SkuListSchema,
  SkuResponseSchema,
  SkuSummaryListSchema,
  SpuDetailResponseSchema,
} from "@/lib/schemas/goods"
import { describe, expect, it } from "vitest"

const goodsPayload = {
  id: 1,
  shopCode: "AMZ-US-1",
  platformSku: "P-001",
  relatedSkuCode: null,
  relatedSkuName: null,
  salesId: "S-001",
  name: "测试商品",
  salesStatus: "ON_SALE",
  salesPlatform: "AMAZON",
  productAttributes: [],
  platformAttributes: [],
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-01T00:00:00",
}

const skuPayload = {
  id: 2,
  spuCode: "SPU-001",
  skuCode: "SKU-001",
  name: "测试 SKU",
  type: "SINGLE",
  // BigDecimal 以字符串形式返回也应被接受
  price: "12.50",
  status: 1,
  attributes: [],
  components: null,
  images: "https://cdn.example/sku-1.png,https://cdn.example/sku-2.png",
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-01T00:00:00",
}

describe("goods 域响应契约", () => {
  it("GoodsResponse 解析真实形状（含可空字段）", () => {
    expect(GoodsResponseSchema.parse(goodsPayload)).toEqual(goodsPayload)
  })

  it("GoodsResponse.strict()：后端新增字段立刻暴露而非静默丢弃，缺少 shopCode 校验失败", () => {
    const drifted = { ...goodsPayload, newBackendField: "surprise" }
    const parsed = GoodsResponseSchema.safeParse(drifted)
    expect(parsed.success).toBe(false)

    const { shopCode: _omit, ...withoutShop } = goodsPayload
    expect(GoodsResponseSchema.safeParse(withoutShop).success).toBe(false)
  })

  it("GoodsPageSchema 解析分页包装", () => {
    const pagePayload = { content: [goodsPayload], total: 1, page: 0, size: 20 }
    expect(GoodsPageSchema.parse(pagePayload)).toEqual(pagePayload)
  })

  it("SkuResponse 的 BigDecimal 接受 number 与 string", () => {
    expect(SkuResponseSchema.parse(skuPayload).price).toBe("12.50")
    expect(SkuResponseSchema.parse({ ...skuPayload, price: 12.5 }).price).toBe(12.5)
  })

  it("SpuDetailResponse 继承 SpuResponse 的 strict 语义（extend 不放宽）", () => {
    const base = {
      id: 3,
      spuCode: "SPU-001",
      name: "测试 SPU",
      description: "",
      categoryCode: "CAT-001",
      categoryName: "分类",
      brand: "brand",
      images: "",
      status: 1,
      attributeGroupCodes: [],
      extraAttributeCodes: [],
      resolvedAttributes: [],
      createdAt: "2026-01-01T00:00:00",
      updatedAt: "2026-01-01T00:00:00",
      skus: [],
    }
    expect(SpuDetailResponseSchema.safeParse(base).success).toBe(true)
    expect(SpuDetailResponseSchema.safeParse({ ...base, unknownField: 1 }).success).toBe(false)
  })

  it("GoodsListSchema / SkuListSchema(含组合品) / SkuSummaryListSchema 严格解析", () => {
    expect(GoodsListSchema.parse([goodsPayload])).toEqual([goodsPayload])
    const bundleSku = {
      ...skuPayload,
      id: 10,
      skuCode: "SKU-BUNDLE-1",
      type: "BUNDLE",
      components: [
        {
          componentSkuId: 2,
          componentSkuCode: "SKU-001",
          componentSkuName: "测试 SKU",
          quantity: 2,
        },
      ],
    }
    expect(SkuListSchema.parse([skuPayload, bundleSku])).toEqual([skuPayload, bundleSku])
    const summary = {
      id: 2,
      skuCode: "SKU-001",
      name: "测试 SKU",
      type: "SINGLE",
      price: 12.5,
      status: 1,
      images: "https://cdn.example/sku-1.png",
    }
    expect(SkuSummaryListSchema.parse([summary])).toEqual([summary])
    expect(SkuSummaryListSchema.safeParse([{ ...summary, extra: true }]).success).toBe(false)
  })
})
