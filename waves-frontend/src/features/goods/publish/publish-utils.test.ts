import type { SaveSpuListingRequest } from "@/lib/schemas/spu-publish"
import type { PublishMetadataResponse } from "@/lib/schemas/sync"
import { describe, expect, it } from "vitest"
import {
  applyBatchFillPrices,
  applyDefaultChannelConfig,
  buildChannelSnapshot,
  computeLocalPrecheck,
  generateSlugHandle,
  mergeIssues,
  resolveIssueAnchorId,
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
  })
})
