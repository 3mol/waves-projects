import {
  applyFormulaPricing,
  formatBytes,
  formatSupplierBadge,
  parseOfferInputPreview,
  validateDraftBeforeImport,
} from "@/features/goods/sourcing/sourcing-utils"
import type { SourcingSkuDraftDto } from "@/lib/schemas/sourcing"
import { describe, expect, it } from "vitest"

const baseSku: SourcingSkuDraftDto = {
  sourceSkuId: "1",
  skuCode: "SKU-1",
  name: "紫色 / 标准",
  type: "SINGLE",
  specs: { 颜色: "紫色" },
  costPriceCny: 10,
  salePrice: 10,
  sourceStock: 50,
  selected: true,
  imageUrl: null,
  sourceImageUrl: null,
  mediaAssetCode: null,
}

describe("sourcing-utils", () => {
  it("parses deduplicated 1688 offer links and estimates Apify cost", () => {
    const res = parseOfferInputPreview(
      [
        "https://detail.1688.com/offer/1016049101328.html?spm=a2615.1",
        "1016049101328, https://m.1688.com/offer/1057376718563.html",
        "not-a-valid-link",
      ].join("\n"),
    )
    expect(res.offerIds).toEqual(["1016049101328", "1057376718563"])
    expect(res.duplicateCount).toBe(1)
    expect(res.invalidInputs).toEqual(["not-a-valid-link"])
    expect(res.estimatedCostUsd).toBe(0.004)
  })

  it("applies formula pricing only to selected SKUs and clamps negative prices to 0", () => {
    const updated = applyFormulaPricing(
      [baseSku, { ...baseSku, skuCode: "SKU-2", costPriceCny: 20, salePrice: 20, selected: false }],
      1.8,
      5,
    )
    expect(updated[0]?.salePrice).toBe(23)
    expect(updated[1]?.salePrice).toBe(20)

    const clamped = applyFormulaPricing([baseSku], 0, -5)
    expect(clamped[0]?.salePrice).toBe(0)
  })

  it("validates draft blocking rules matching backend SourcingImportService", () => {
    expect(
      validateDraftBeforeImport({
        targetCategoryCode: "",
        targetSpuCode: "",
        title: "",
        brand: "",
        specMappings: [
          {
            sourceAxisName: "颜色",
            sourceAxisNameTranslated: null,
            mode: "MAP_EXISTING",
            targetAttributeCode: "",
            newAttributeName: null,
          },
        ],
        skuDrafts: [
          { ...baseSku, skuCode: "DUP", salePrice: -1 },
          { ...baseSku, skuCode: "DUP", name: "" },
        ],
      }),
    ).toEqual([
      "请选择目标商品类目",
      "请填写目标 SPU 编码",
      "请填写商品标题",
      "请填写品牌（SPU 必填项）",
      "SKU DUP 售价不能为负数",
      "草稿内存在重复 SKU 编码：DUP",
      "SKU DUP 缺少名称",
      "规格轴「颜色」选择了映射已有属性，但尚未选择属性编码",
    ])

    expect(
      validateDraftBeforeImport({
        targetCategoryCode: "CAT-1",
        targetSpuCode: "SPU-1",
        title: "披萨铲",
        brand: "其它",
        specMappings: [],
        skuDrafts: [baseSku],
      }),
    ).toEqual([])
  })

  it("formats bytes and supplier badges", () => {
    expect(formatBytes(null)).toBe("-")
    expect(formatBytes(512)).toBe("512 B")
    expect(formatBytes(2048)).toBe("2.0 KB")
    expect(formatBytes(2 * 1024 * 1024)).toBe("2.00 MB")
    expect(formatSupplierBadge("super_factory")).toBe("超级工厂")
    expect(formatSupplierBadge("verified_merchant")).toBe("实力商家")
    expect(formatSupplierBadge("origin_flagship")).toBe("源头旗舰")
    expect(formatSupplierBadge("unknown")).toBeNull()
  })
})
