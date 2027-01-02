// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react"
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { SpuPublishWorkbench } from "./spu-publish-workbench"

const mocks = vi.hoisted(() => ({
  saveDraft: vi.fn(),
  syncSkus: vi.fn(),
  precheck: vi.fn(),
  publish: vi.fn(),
  unpublish: vi.fn(),
  retry: vi.fn(),
  refetchMeta: vi.fn(),
  listing: {
    id: 11,
    spuCode: "SPU-TEE-1",
    shopCode: "MEDUSA",
    salesPlatform: "INDEPENDENT" as const,
    publishStatus: "PUBLISH_FAILED" as const,
    targetStatus: "published",
    title: "Classic Tee",
    subtitle: "Cotton",
    handle: "waves-medusa-spu-tee-1",
    description: "Everyday tee",
    thumbnailUrl: "https://img.example/1.png",
    imageUrls: ["https://img.example/1.png"],
    options: [{ title: "Size", values: ["S", "M"] }],
    channelConfig: {
      salesChannelIds: [] as string[],
      shippingProfileId: null as string | null,
      categoryIds: [] as string[],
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
        skuCode: "TEE-S",
        platformSku: "TEE-S",
        variantTitle: "S",
        selected: true,
        options: { Size: "S" } as Record<string, string>,
        prices: [{ currencyCode: "usd", amount: 29.5 }],
        allowBackorder: false,
        barcode: null,
        externalVariantId: null,
      },
      {
        skuCode: "TEE-M",
        platformSku: "TEE-M",
        variantTitle: "M",
        selected: true,
        options: { Size: "M" } as Record<string, string>,
        prices: [] as { currencyCode: string; amount: number }[],
        allowBackorder: false,
        barcode: null,
        externalVariantId: null,
      },
    ],
    externalProductId: null,
    lastPublishRequestId: "PUB-1",
    lastErrorCode: "SKU_CONFLICT",
    lastErrorMessage: "SKU TEE-S 在 Medusa 中已存在（HTTP 400）",
    lastPublishedAt: null,
    createdAt: "2026-12-26T10:00:00",
    updatedAt: "2026-12-26T10:00:00",
  },
  metadata: {
    shopCode: "MEDUSA",
    salesPlatform: "INDEPENDENT" as const,
    adapterName: "MedusaProductPusher",
    adapterEnabled: true,
    reachable: true,
    errorMessage: null,
    salesChannels: [{ id: "sc_1", name: "Default Sales Channel", disabled: false }],
    shippingProfiles: [{ id: "sp_1", name: "Standard Shipping", type: "default" }],
    regions: [],
    supportedCurrencies: ["usd", "eur"],
    stockLocations: [{ id: "sloc_1", name: "Main" }],
    categories: [
      { id: "pcat_1", name: "Tees", handle: "tees", active: true, parentCategoryId: null },
    ],
    fetchedAt: "2026-12-26T10:00:00Z",
  },
  logs: [
    {
      id: 1,
      listingId: 11,
      publishRequestId: "PUB-1",
      action: "CREATE_OR_UPDATE" as const,
      status: "FAILED",
      errorCode: "SKU_CONFLICT",
      errorSummary: "SKU TEE-S 在 Medusa 中已存在（HTTP 400）",
      stepLogs: [
        {
          step: "create_product",
          label: "创建商品",
          status: "FAILED",
          durationMs: 120,
          httpStatus: 400,
          detail: "SKU 冲突",
          rawError: '{"message":"Variant sku already exists"}',
        },
      ],
      operatorName: "admin",
      startedAt: "2026-12-26T10:00:00",
      finishedAt: "2026-12-26T10:00:01",
    },
  ],
}))

vi.mock("@tanstack/react-router", () => ({
  Link: ({ children, ...rest }: { children: React.ReactNode; to?: string }) => (
    <a href={rest.to ?? "#"}>{children}</a>
  ),
}))

vi.mock("@/lib/api/inventory", () => ({
  listSellableInventory: vi.fn().mockResolvedValue({
    snapshots: {
      content: [
        { skuCode: "TEE-S", sellableQty: 42 },
        { skuCode: "TEE-M", sellableQty: 0 },
      ],
      total: 2,
      page: 0,
      size: 200,
    },
    crossPoolWarnings: [],
  }),
}))

vi.mock("@/lib/queries/use-base", () => ({
  useActiveShops: () => ({ data: [{ shopCode: "MEDUSA", shopName: "Medusa" }] }),
  useResolvedExchangeRates: (fromCurrency: string, targets: string[]) => {
    const table: Record<string, number> = {
      "CNY->USD": 0.138889,
      "CNY->EUR": 0.127389,
      "USD->USD": 1,
      "USD->EUR": 0.917197,
    }
    const items = targets.map((to) => {
      const rate = table[`${fromCurrency}->${to}`] ?? null
      return {
        fromCurrency,
        toCurrency: to,
        rate,
        effectiveDate: "2026-01-01",
        triangulated: fromCurrency !== "CNY" && to !== "CNY" && fromCurrency !== to,
        isLoading: false,
        error: rate == null ? "missing" : null,
      }
    })
    const rateByCurrency: Record<string, number> = {}
    for (const item of items) {
      if (item.rate != null) rateByCurrency[item.toCurrency] = item.rate
    }
    return { items, rateByCurrency, isLoading: false }
  },
}))

vi.mock("@/lib/queries/use-goods", () => ({
  useSpu: () => ({
    data: {
      spuCode: "SPU-TEE-1",
      name: "Classic Tee",
      resolvedAttributes: [
        {
          code: "COLOR",
          name: "Color",
          valueType: "ENUM",
          unit: "",
          options: ["Black", "White"],
          required: false,
        },
      ],
    },
  }),
  useSkuDetailsBySpu: () => ({
    data: [
      {
        skuCode: "TEE-S",
        name: "Tee S",
        price: 29.5,
        status: 1,
        attributes: [{ code: "COLOR", name: "Color", value: "Black", unit: "", valueType: "ENUM" }],
      },
      {
        skuCode: "TEE-M",
        name: "Tee M",
        price: 32,
        status: 1,
        attributes: [{ code: "COLOR", name: "Color", value: "White", unit: "", valueType: "ENUM" }],
      },
    ],
  }),
  useSkusBySpu: () => ({
    data: [
      { skuCode: "TEE-S", name: "Tee S", price: 29.5, status: 1 },
      { skuCode: "TEE-M", name: "Tee M", price: 32, status: 1 },
    ],
  }),
}))

vi.mock("@/lib/queries/use-spu-publish", () => ({
  useSpuListingPrepare: () => ({ data: mocks.listing, isLoading: false, error: null }),
  useSpuPublishLogs: () => ({ data: mocks.logs, isLoading: false }),
  useSaveSpuListingDraft: () => ({ mutateAsync: mocks.saveDraft, isPending: false }),
  useSyncSpuListingSkus: () => ({ mutateAsync: mocks.syncSkus, isPending: false }),
  usePrecheckSpuListing: () => ({ mutateAsync: mocks.precheck, isPending: false }),
  usePublishSpuListing: () => ({ mutateAsync: mocks.publish, isPending: false }),
  useUnpublishSpuListing: () => ({ mutateAsync: mocks.unpublish, isPending: false }),
}))

vi.mock("@/lib/queries/use-sync", () => ({
  usePublishMetadata: () => ({
    data: mocks.metadata,
    isFetching: false,
    refetch: mocks.refetchMeta,
  }),
  useRetryProductPublish: () => ({ mutateAsync: mocks.retry, isPending: false }),
}))

function renderWorkbench() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <SpuPublishWorkbench spuCode="SPU-TEE-1" shopCode="MEDUSA" />
    </QueryClientProvider>,
  )
}

const defaultListing = structuredClone(mocks.listing)

beforeEach(() => {
  vi.clearAllMocks()
  mocks.listing = structuredClone(defaultListing)
  Element.prototype.scrollIntoView = vi.fn()
  mocks.saveDraft.mockResolvedValue(mocks.listing)
  mocks.syncSkus.mockResolvedValue(mocks.listing)
  mocks.precheck.mockResolvedValue({
    publishable: true,
    blockingCount: 0,
    warningCount: 0,
    channelReachable: true,
    issues: [],
  })
  mocks.publish.mockResolvedValue({ ...mocks.listing, publishStatus: "PUBLISHING" })
})

afterEach(() => {
  cleanup()
})

describe("SpuPublishWorkbench", () => {
  it("auto-fills defaults, blocks publish when missing variant price, fixes and publishes", async () => {
    renderWorkbench()

    // 自动预填默认销售渠道与运费方案
    await waitFor(() => {
      const profileSelect = screen.getByLabelText(/运费方案/) as HTMLSelectElement
      expect(profileSelect.value).toBe("sp_1")
    })

    // TEE-M 缺少售价 -> 发布按钮禁用
    const publishBtn = screen.getByRole("button", { name: /发布到渠道/ }) as HTMLButtonElement
    expect(publishBtn.disabled).toBe(true)

    // 切换到「待处理」并点击「去修改」定位到变体行
    fireEvent.click(screen.getByRole("button", { name: /待处理/ }))
    expect(screen.getByText("TEE-M 缺少售价")).toBeTruthy()
    fireEvent.click(screen.getAllByRole("button", { name: "去修改" })[0])
    expect(Element.prototype.scrollIntoView).toHaveBeenCalled()

    // 补填 TEE-M USD 售价后发布按钮可用
    const priceInput = screen.getByLabelText("TEE-M USD 售价")
    fireEvent.change(priceInput, { target: { value: "32" } })

    await waitFor(() => {
      expect(publishBtn.disabled).toBe(false)
    })

    fireEvent.click(publishBtn)
    await waitFor(() => {
      expect(mocks.saveDraft).toHaveBeenCalledTimes(1)
      expect(mocks.precheck).toHaveBeenCalledTimes(1)
      expect(mocks.publish).toHaveBeenCalledTimes(1)
    })
  })

  it("renders interactive preview switching and expands failure step logs", async () => {
    renderWorkbench()

    // 预览默认选中 TEE-S (USD 29.5)，点击 M 后切换 SKU
    expect(await screen.findByText("USD 29.5")).toBeTruthy()
    fireEvent.click(screen.getByRole("button", { name: "M" }))
    expect(screen.getByText("USD —")).toBeTruthy()

    // 失败摘要可见，展开记录详情查看步骤与原始返回
    fireEvent.click(screen.getByRole("button", { name: "查看记录" }))
    fireEvent.click(screen.getByRole("button", { name: "查看详情" }))
    expect(screen.getByText("创建商品")).toBeTruthy()
    expect(screen.getByText("HTTP 400")).toBeTruthy()
    fireEvent.click(screen.getByRole("button", { name: "查看原始返回" }))
    expect(screen.getByText('{"message":"Variant sku already exists"}')).toBeTruthy()
  })

  it("syncs updated SKU options from master data and clears duplicate Default error", async () => {
    mocks.listing = {
      ...structuredClone(defaultListing),
      options: [{ title: "Default", values: ["Default"] }],
      channelConfig: {
        ...structuredClone(defaultListing.channelConfig),
        salesChannelIds: ["sc_1"],
        shippingProfileId: "sp_1",
      },
      variants: [
        {
          ...structuredClone(defaultListing.variants[0]),
          options: { Default: "Default" },
          prices: [{ currencyCode: "usd", amount: 29.5 }],
        },
        {
          ...structuredClone(defaultListing.variants[1]),
          options: { Default: "Default" },
          prices: [{ currencyCode: "usd", amount: 32 }],
        },
      ],
    }

    const syncedListing = {
      ...structuredClone(mocks.listing),
      options: [{ title: "高度", values: ["10cm", "20cm"] }],
      variants: [
        {
          ...structuredClone(mocks.listing.variants[0]),
          variantTitle: "10cm",
          options: { 高度: "10cm" },
        },
        {
          ...structuredClone(mocks.listing.variants[1]),
          variantTitle: "20cm",
          options: { 高度: "20cm" },
        },
      ],
    }
    mocks.syncSkus.mockResolvedValue(syncedListing)

    renderWorkbench()

    // 初始存在规格组合重复，发布按钮禁用
    const publishBtn = screen.getByRole("button", { name: /发布到渠道/ }) as HTMLButtonElement
    expect(publishBtn.disabled).toBe(true)
    fireEvent.click(screen.getByRole("button", { name: /待处理/ }))
    expect(screen.getByText("TEE-M 规格组合重复")).toBeTruthy()

    // 点击「同步 SKU 规格」弹出确认框，确认后先保存再同步再预检
    fireEvent.click(screen.getByRole("button", { name: "同步 SKU 规格" }))
    expect(screen.getByText(/清空你在本页自定义的属性名与属性值配置/)).toBeTruthy()
    fireEvent.click(screen.getByRole("button", { name: "确认同步" }))
    await waitFor(() => {
      expect(mocks.saveDraft).toHaveBeenCalledTimes(1)
      expect(mocks.syncSkus).toHaveBeenCalledWith(11)
      expect(mocks.precheck).toHaveBeenCalledTimes(1)
    })

    // 渲染规格列更新为高度，变体下拉选中 10cm / 20cm，重复报错清除且发布按钮可用
    expect(await screen.findByDisplayValue("高度")).toBeTruthy()
    expect((screen.getByLabelText("TEE-S 高度") as HTMLSelectElement).value).toBe("10cm")
    expect((screen.getByLabelText("TEE-M 高度") as HTMLSelectElement).value).toBe("20cm")
    expect(screen.queryByText("TEE-M 规格组合重复")).toBeNull()
    expect(publishBtn.disabled).toBe(false)
  })

  it("supports custom option editing, live preview sync, and removing then re-adding a SKU", async () => {
    mocks.listing = {
      ...structuredClone(defaultListing),
      channelConfig: {
        ...structuredClone(defaultListing.channelConfig),
        salesChannelIds: ["sc_1"],
        shippingProfileId: "sp_1",
      },
      variants: [
        {
          ...structuredClone(defaultListing.variants[0]),
          prices: [{ currencyCode: "usd", amount: 29.5 }],
        },
        {
          ...structuredClone(defaultListing.variants[1]),
          prices: [{ currencyCode: "usd", amount: 32 }],
        },
      ],
    }

    renderWorkbench()

    // 新增自定义属性并重命名、添加值
    fireEvent.change(screen.getByLabelText("新属性名"), { target: { value: "Material" } })
    fireEvent.click(screen.getByRole("button", { name: "添加属性" }))
    expect(screen.getByLabelText("属性名 Material")).toBeTruthy()

    const valueInput = screen.getByLabelText("为 Material 添加属性值")
    fireEvent.change(valueInput, { target: { value: "Cotton, Linen" } })
    fireEvent.keyDown(valueInput, { key: "Enter" })

    // 在表格里给变体选属性值
    fireEvent.change(screen.getByLabelText("TEE-S Material"), { target: { value: "Cotton" } })
    fireEvent.change(screen.getByLabelText("TEE-M Material"), { target: { value: "Linen" } })

    // 重命名属性名后预览同步更新
    const nameInput = screen.getByLabelText("属性名 Material")
    fireEvent.change(nameInput, { target: { value: "Fabric" } })
    fireEvent.blur(nameInput)
    expect(await screen.findByLabelText("属性名 Fabric")).toBeTruthy()
    expect(screen.getByLabelText("TEE-S Fabric")).toBeTruthy()

    // 删除该属性维度
    fireEvent.click(screen.getByLabelText("删除属性 Fabric"))
    expect(screen.queryByLabelText("属性名 Fabric")).toBeNull()

    // 清空平台 SKU 后显示「恢复」按钮并可一键恢复
    const pSkuInput = screen.getByLabelText("TEE-M 平台 SKU") as HTMLInputElement
    fireEvent.change(pSkuInput, { target: { value: "" } })
    fireEvent.click(screen.getByRole("button", { name: "恢复" }))
    expect(pSkuInput.value).toBe("TEE-M")

    // 移除 TEE-M 变体，再通过「添加 SKU」重新加入列表并保留售价
    fireEvent.click(screen.getByLabelText("移除变体 TEE-M"))
    expect(screen.queryByLabelText("TEE-M 平台 SKU")).toBeNull()

    fireEvent.click(screen.getByRole("button", { name: "添加 SKU (1)" }))
    fireEvent.click(await screen.findByText("TEE-M"))

    expect(await screen.findByLabelText("TEE-M 平台 SKU")).toBeTruthy()
    expect((screen.getByLabelText("TEE-M 平台 SKU") as HTMLInputElement).value).toBe("TEE-M")
    expect((screen.getByLabelText("TEE-M USD 售价") as HTMLInputElement).value).toBe("32")
  })

  it("removes raw price buttons, displays FX rates, and recalculates SKU prices when markup multiplier changes", async () => {
    mocks.listing = {
      ...structuredClone(defaultListing),
      variants: [
        {
          ...structuredClone(defaultListing.variants[0]),
          prices: [{ currencyCode: "usd", amount: 29.5 }],
        },
        { ...structuredClone(defaultListing.variants[1]), prices: [] },
      ],
    }

    renderWorkbench()

    // 旧按钮已移除
    expect(screen.queryByRole("button", { name: /填入原价/ })).toBeNull()
    expect(screen.queryByRole("button", { name: /按原价换算 EUR/ })).toBeNull()

    // 默认倍率 2.5，展示实时汇率，且首次加载不覆盖已保存售价
    const multiplierInput = (await screen.findByLabelText("加价倍率")) as HTMLInputElement
    expect(multiplierInput.value).toBe("2.5")
    expect(screen.getByText("1 CNY = 0.138889 USD")).toBeTruthy()
    expect(screen.getByText("1 CNY = 0.127389 EUR")).toBeTruthy()
    expect((screen.getByLabelText("TEE-S USD 售价") as HTMLInputElement).value).toBe("29.5")

    // 修改加价倍率为 3，联动重算所有已勾选 SKU 售价：TEE-S=29.5, TEE-M=32
    fireEvent.change(multiplierInput, { target: { value: "3" } })
    await waitFor(() => {
      expect((screen.getByLabelText("TEE-S USD 售价") as HTMLInputElement).value).toBe(
        String(Number((29.5 * 0.138889 * 3).toFixed(2))),
      )
      expect((screen.getByLabelText("TEE-S EUR 售价") as HTMLInputElement).value).toBe(
        String(Number((29.5 * 0.127389 * 3).toFixed(2))),
      )
      expect((screen.getByLabelText("TEE-M USD 售价") as HTMLInputElement).value).toBe(
        String(Number((32 * 0.138889 * 3).toFixed(2))),
      )
      expect((screen.getByLabelText("TEE-M EUR 售价") as HTMLInputElement).value).toBe(
        String(Number((32 * 0.127389 * 3).toFixed(2))),
      )
    })
  })
})
