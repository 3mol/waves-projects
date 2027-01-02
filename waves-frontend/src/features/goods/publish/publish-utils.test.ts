import type { SaveSpuListingRequest } from "@/lib/schemas/spu-publish"
import type { PublishMetadataResponse } from "@/lib/schemas/sync"
import { describe, expect, it, vi } from "vitest"
import {
  DEFAULT_MARKUP_MULTIPLIER,
  addOptionDimension,
  addOptionValue,
  addVariantToDraft,
  applyBatchFillPrices,
  applyDefaultChannelConfig,
  applyMarkupPricing,
  buildChannelSnapshot,
  computeLocalPrecheck,
  generateSlugHandle,
  mergeIssues,
  removeOptionDimension,
  removeOptionValue,
  removeVariantFromDraft,
  renameOptionDimension,
  resolveIssueAnchorId,
  resolvePublishImageUrl,
  setVariantOptionValue,
} from "./publish-utils"

const sampleMetadata: PublishMetadataResponse = {
  shopCode: "MEDUSA",
  salesPlatform: "INDEPENDENT",
  adapterName: "MedusaProductPusher",
  adapterEnabled: true,
  reachable: true,
  errorMessage: null,
  salesChannels: [
    { id: "sc_disabled", name: "Old", disabled: true },
    { id: "sc_default", name: "Default Sales Channel", disabled: false },
  ],
  shippingProfiles: [
    { id: "sp_custom", name: "Custom", type: "custom" },
    { id: "sp_default", name: "Default Profile", type: "default" },
  ],
  regions: [{ id: "reg_us", name: "US", currencyCode: "usd", countries: ["US"] }],
  supportedCurrencies: ["usd", "eur"],
  stockLocations: [{ id: "sloc_1", name: "Main" }],
  categories: [],
  fetchedAt: "2026-12-26T10:00:00Z",
}

function makeDraft(overrides?: Partial<SaveSpuListingRequest>): SaveSpuListingRequest {
  return {
    title: "Classic Tee",
    subtitle: "",
    handle: "waves-medusa-spu-1",
    description: "Cotton",
    targetStatus: "published",
    thumbnailUrl: "https://img.example/1.png",
    imageUrls: ["https://img.example/1.png"],
    options: [{ title: "Size", values: ["S", "M"] }],
    channelConfig: {
      salesChannelIds: ["sc_default"],
      shippingProfileId: "sp_default",
      categoryIds: [],
      discountable: true,
      weight: null,
      length: null,
      width: null,
      height: null,
      originCountry: null,
      hsCode: null,
      material: null,
    },
    variants: [
      {
        skuCode: "SKU-S",
        platformSku: "SKU-S",
        variantTitle: "S",
        selected: true,
        options: { Size: "S" },
        prices: [{ currencyCode: "usd", amount: 29.5 }],
        allowBackorder: false,
        barcode: null,
        externalVariantId: null,
      },
      {
        skuCode: "SKU-M",
        platformSku: "SKU-M",
        variantTitle: "M",
        selected: true,
        options: { Size: "M" },
        prices: [{ currencyCode: "eur", amount: 27 }],
        allowBackorder: false,
        barcode: null,
        externalVariantId: null,
      },
    ],
    ...overrides,
  }
}

describe("publish-utils", () => {
  it("generates valid slug handle and applies default channel config", () => {
    expect(generateSlugHandle("MEDUSA", "SPU_TEE 01")).toBe("waves-medusa-spu-tee-01")

    const res = applyDefaultChannelConfig(
      { ...makeDraft().channelConfig, salesChannelIds: [], shippingProfileId: null },
      sampleMetadata,
    )
    expect(res.changed).toBe(true)
    expect(res.config.salesChannelIds).toEqual(["sc_default"])
    expect(res.config.shippingProfileId).toBe("sp_default")
  })

  it("batch fills prices for selected variants and builds snapshot", () => {
    const updated = applyBatchFillPrices(
      makeDraft().variants,
      { "SKU-S": 30, "SKU-M": 35 },
      "EUR",
      0.9,
    )
    expect(updated[0].prices.find((p) => p.currencyCode === "eur")?.amount).toBe(27)
    expect(updated[1].prices.find((p) => p.currencyCode === "eur")?.amount).toBe(31.5)

    const snap = buildChannelSnapshot(sampleMetadata, { "SKU-S": 10 })
    expect(snap.enabledSalesChannelIds).toEqual(["sc_default"])
    expect(snap.validShippingProfileIds).toEqual(["sp_custom", "sp_default"])
    expect(snap.regionCurrencyCodes).toEqual(["USD", "EUR"])
  })

  it("computes local precheck issues including blocking rules and zero-stock warning", () => {
    const okIssues = computeLocalPrecheck(makeDraft(), "MEDUSA", sampleMetadata, { "SKU-S": 0 })
    expect(okIssues.filter((i) => i.severity === "ERROR")).toHaveLength(0)
    expect(okIssues.filter((i) => i.code === "SELLABLE_STOCK_ZERO")).toHaveLength(1)

    const broken = makeDraft({
      title: "",
      handle: "BAD HANDLE",
      imageUrls: ["ftp://invalid"],
      channelConfig: { ...makeDraft().channelConfig, salesChannelIds: [], shippingProfileId: null },
      variants: [
        {
          ...makeDraft().variants[0],
          options: { Size: "S" },
          prices: [],
        },
        {
          ...makeDraft().variants[1],
          platformSku: "SKU-S",
          options: { Size: "S" },
          prices: [{ currencyCode: "usd", amount: -1 }],
        },
      ],
    })
    const codes = computeLocalPrecheck(
      broken,
      "MEDUSA",
      { ...sampleMetadata, reachable: false, errorMessage: "连接失败" },
      {},
    ).map((i) => i.code)

    expect(codes).toContain("TITLE_REQUIRED")
    expect(codes).toContain("HANDLE_INVALID")
    expect(codes).toContain("IMAGE_URL_INVALID")
    expect(codes).toContain("CHANNEL_READY")
    expect(codes).toContain("SALES_CHANNEL_REQUIRED")
    expect(codes).toContain("SHIPPING_PROFILE_REQUIRED")
    expect(codes).toContain("PLATFORM_SKU_DUPLICATE")
    expect(codes).toContain("VARIANT_OPTION_DUPLICATE")
    expect(codes).toContain("PRICE_INVALID")
    expect(codes).toContain("PRICE_CURRENCY_REQUIRED")
  })

  it("maps semantic fieldPath to local anchor ID and deduplicates merged issues", () => {
    const issue = {
      code: "SHIPPING_PROFILE_REQUIRED",
      severity: "ERROR" as const,
      scope: "CHANNEL_CONFIG" as const,
      fieldPath: "channelConfig.shippingProfileId",
      targetCode: "MEDUSA",
      title: "未选择运费方案",
      message: "买家结账无法匹配物流",
    }
    expect(resolveIssueAnchorId(issue)).toBe("field-shipping-profile")
    expect(
      resolveIssueAnchorId({
        ...issue,
        scope: "VARIANT",
        fieldPath: "variants[0].prices",
        targetCode: "SKU-S",
      }),
    ).toBe("variant-row-SKU-S")
    expect(mergeIssues([issue], [issue])).toHaveLength(1)
    expect(
      resolveIssueAnchorId({
        ...issue,
        scope: "VARIANT",
        fieldPath: "options",
        targetCode: null,
      }),
    ).toBe("field-options-section")
  })

  it("supports custom option add, rename, value mutations, and remove", () => {
    let draft = makeDraft()
    // Add dimension with value mapping from SPU attribute
    draft = addOptionDimension(draft, "Color", ["Black"], { "SKU-S": "Black", "SKU-M": "White" })
    expect(draft.options.map((o) => o.title)).toEqual(["Size", "Color"])
    expect(draft.options[1].values).toEqual(["Black", "White"])
    expect(draft.variants[0].options).toEqual({ Size: "S", Color: "Black" })
    expect(draft.variants[0].variantTitle).toBe("S / Black")

    // Add duplicate dimension ignored
    expect(addOptionDimension(draft, "color").options).toHaveLength(2)

    // Rename dimension migrates variant keys
    draft = renameOptionDimension(draft, "Color", "Shade")
    expect(draft.options[1].title).toBe("Shade")
    expect(draft.variants[0].options).toEqual({ Size: "S", Shade: "Black" })

    // Add values supports Chinese and English commas
    draft = addOptionValue(draft, "Shade", "Navy，Green, Black")
    expect(draft.options[1].values).toEqual(["Black", "White", "Navy", "Green"])

    // Set variant option value syncs new value into option.values and updates variantTitle
    draft = setVariantOptionValue(draft, "SKU-S", "Shade", "Olive")
    expect(draft.options[1].values).toContain("Olive")
    expect(draft.variants[0].variantTitle).toBe("S / Olive")

    // Remove value clears matching variant slot
    draft = removeOptionValue(draft, "Shade", "Olive")
    expect(draft.variants[0].options.Shade).toBeUndefined()
    expect(draft.variants[0].variantTitle).toBe("S")

    // Remove dimension cleans all variant keys
    draft = removeOptionDimension(draft, "Shade")
    expect(draft.options.map((o) => o.title)).toEqual(["Size"])
    expect(draft.variants[1].options).toEqual({ Size: "M" })
    expect(draft.variants[1].variantTitle).toBe("M")
  })

  it("removes and re-adds SKU variants with cached field restoration and validates option errors", () => {
    const initial = makeDraft({
      variants: [
        {
          ...makeDraft().variants[0],
          platformSku: "",
          barcode: "BC-9",
          externalVariantId: "var_s",
        },
        makeDraft().variants[1],
      ],
    })
    const removedCache = initial.variants[0]
    const afterRemove = removeVariantFromDraft(initial, "SKU-S")
    expect(afterRemove.variants.map((v) => v.skuCode)).toEqual(["SKU-M"])

    // Re-add from cache restores prices, barcode, externalVariantId, and blank platformSku -> skuCode
    const restored = addVariantToDraft(
      afterRemove,
      { skuCode: "SKU-S", name: "Tee S", price: 19.9 },
      removedCache,
      "USD",
    )
    const vS = restored.variants.find((v) => v.skuCode === "SKU-S")
    expect(vS?.platformSku).toBe("SKU-S")
    expect(vS?.barcode).toBe("BC-9")
    expect(vS?.externalVariantId).toBe("var_s")
    expect(vS?.selected).toBe(true)

    // Precheck flags duplicate option titles & multi-variant without options
    const dupCodes = computeLocalPrecheck(
      makeDraft({
        options: [
          { title: "Color", values: ["Black"] },
          { title: "color", values: ["White"] },
        ],
      }),
      "MEDUSA",
      sampleMetadata,
      {},
    ).map((i) => i.code)
    expect(dupCodes).toContain("OPTION_TITLE_DUPLICATE")

    const noOptCodes = computeLocalPrecheck(
      makeDraft({ options: [] }),
      "MEDUSA",
      sampleMetadata,
      {},
    ).map((i) => i.code)
    expect(noOptCodes).toContain("OPTIONS_REQUIRED_FOR_MULTI_VARIANT")
  })

  it("resolvePublishImageUrl 与 computeLocalPrecheck 兼容站内相对素材路径并拦截非法链接", () => {
    expect(
      resolvePublishImageUrl("/storage/waves-dev-public/a.png", "http://dev.local:30081"),
    ).toBe("http://dev.local:30081/storage/waves-dev-public/a.png")
    expect(resolvePublishImageUrl("https://cdn.example.com/a.png", "http://dev.local:30081")).toBe(
      "https://cdn.example.com/a.png",
    )
    expect(resolvePublishImageUrl("//evil.example/a.png", "http://dev.local:30081")).toBe(
      "//evil.example/a.png",
    )

    vi.stubGlobal("window", { location: { origin: "http://dev.local:30081" } })
    try {
      const validRelCodes = computeLocalPrecheck(
        makeDraft({
          imageUrls: ["/storage/waves-dev-public/main.png", "https://cdn.example.com/alt.png"],
        }),
        "MEDUSA",
        sampleMetadata,
        {},
      ).map((i) => i.code)
      expect(validRelCodes).not.toContain("IMAGE_URL_INVALID")

      const invalidCodes = computeLocalPrecheck(
        makeDraft({ imageUrls: ["ftp://bad.example/a.png", "//evil.example/b.png"] }),
        "MEDUSA",
        sampleMetadata,
        {},
      ).map((i) => i.code)
      expect(invalidCodes).toContain("IMAGE_URL_INVALID")
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it("applyMarkupPricing 按汇率与加价倍率批量计算多币种售价并跳过未勾选 SKU", () => {
    expect(DEFAULT_MARKUP_MULTIPLIER).toBe(2.5)
    const variants = [
      { ...makeDraft().variants[0], skuCode: "SKU-A", selected: true, prices: [] },
      { ...makeDraft().variants[1], skuCode: "SKU-B", selected: false, prices: [] },
    ]
    const basePrices = { "SKU-A": 2.65, "SKU-B": 10 }
    const rates = { USD: 0.138889, EUR: 0.127389 }

    const priced = applyMarkupPricing(variants, basePrices, rates, 2.5)
    expect(priced[0].prices).toEqual([
      { currencyCode: "usd", amount: 0.92 },
      { currencyCode: "eur", amount: 0.84 },
    ])
    expect(priced[1].prices).toEqual([])

    const repriced = applyMarkupPricing(priced, basePrices, rates, 3)
    expect(repriced[0].prices).toEqual([
      { currencyCode: "usd", amount: 1.1 },
      { currencyCode: "eur", amount: 1.01 },
    ])

    expect(applyMarkupPricing(priced, basePrices, rates, 0)).toBe(priced)
    expect(applyMarkupPricing(priced, basePrices, rates, Number.NaN)).toBe(priced)
  })
})
