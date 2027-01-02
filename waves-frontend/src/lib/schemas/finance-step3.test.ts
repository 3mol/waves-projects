import {
  createExchangeRate,
  listExchangeRates,
  resolveExchangeRate,
  updateExchangeRate,
} from "@/lib/api/base"
import {
  applyBlueAdjustment,
  applyManualRevaluation,
  closeCostAccountingPeriod,
  diffPriceSnapshots,
  listCostAccountingPeriods,
  listInventoryCostAudits,
  listInventoryCostLedgers,
  listInventoryCostSnapshots,
  rebuildCostProjection,
  verifyInventoryCostAuditChain,
} from "@/lib/api/inventory-cost"
import {
  cancelPurchasePriceAdjustment,
  createPurchaseCostCharge,
  createPurchasePriceAdjustment,
  listPurchaseCostCharges,
  listPurchasePriceAdjustments,
  postPurchaseCostCharge,
  postPurchasePriceAdjustment,
  previewPurchaseCostCharge,
  reversePurchaseCostCharge,
} from "@/lib/api/purchase"
import {
  cancelReconciliationStatement,
  confirmReconciliationStatement,
  createCreditTerm,
  createReconciliationStatement,
  exportReconciliationStatement,
  getSettlementAging,
  listCreditTerms,
  listReconciliationStatements,
  listSettlementAgingRows,
  recordReconciliationFeedback,
  resolveReconciliationDiscrepancy,
  sendReconciliationStatement,
  updateCreditTerm,
} from "@/lib/api/settlement"
import { ExchangeRateResponseSchema, ResolvedExchangeRateResponseSchema } from "@/lib/schemas/base"
import {
  AuditChainVerificationResponseSchema,
  CostAccountingPeriodResponseSchema,
  CostAdjustmentExecutionResponseSchema,
  InventoryCostAuditLogResponseSchema,
  InventoryCostLedgerResponseSchema,
  InventoryCostSnapshotResponseSchema,
  PriceSnapshotDiffResponseSchema,
  ProjectionRebuildResponseSchema,
  previewProspectiveAdjustment,
} from "@/lib/schemas/inventory"
import {
  PurchaseCostChargeAllocationPreviewResponseSchema,
  PurchaseCostChargeResponseSchema,
  PurchasePriceAdjustmentResponseSchema,
} from "@/lib/schemas/purchase"
import {
  AgingAnalysisResponseSchema,
  CounterpartyCreditTermResponseSchema,
  ReconciliationStatementResponseSchema,
  previewFxGainLoss,
} from "@/lib/schemas/settlement"
import { afterEach, describe, expect, it, vi } from "vitest"

function stubFetchOk(data: unknown) {
  const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
    status: 200,
    json: async () => ({ code: 200, message: "ok", data }),
  }))
  vi.stubGlobal("fetch", fetchMock)
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe("阶段 3 第 3 站 纯函数试算", () => {
  it("previewProspectiveAdjustment 处理正常吸收、零成本保底与零库存差异", () => {
    const normal = previewProspectiveAdjustment({
      onHandQty: 100,
      totalCostBase: 1000,
      movingAvgUnitCost: 10,
      deltaCostBase: -200,
      strategy: "ABSORB_ALL_WITH_FLOOR",
    })
    expect(normal.absorbedCostBase).toBe(-200)
    expect(normal.negativeFloorVarianceBase).toBe(0)
    expect(normal.totalCostAfter).toBe(800)
    expect(normal.unitCostAfter).toBe(8)

    const floor = previewProspectiveAdjustment({
      onHandQty: 10,
      totalCostBase: 50,
      movingAvgUnitCost: 5,
      deltaCostBase: -120,
      strategy: "ABSORB_ALL_WITH_FLOOR",
    })
    expect(floor.absorbedCostBase).toBe(-50)
    expect(floor.negativeFloorVarianceBase).toBe(-70)
    expect(floor.totalCostAfter).toBe(0)
    expect(floor.unitCostAfter).toBe(0)

    const proportional = previewProspectiveAdjustment({
      onHandQty: 40,
      totalCostBase: 400,
      movingAvgUnitCost: 10,
      deltaCostBase: -100,
      strategy: "PROPORTIONAL_ON_HAND",
      originalBatchQty: 100,
    })
    expect(proportional.absorbedCostBase).toBe(-40)
    expect(proportional.soldPortionVarianceBase).toBe(-60)
    expect(proportional.totalCostAfter).toBe(360)

    const zero = previewProspectiveAdjustment({
      onHandQty: 0,
      totalCostBase: 0,
      movingAvgUnitCost: 12.5,
      deltaCostBase: 80,
      strategy: "ABSORB_ALL_WITH_FLOOR",
    })
    expect(zero.absorbedCostBase).toBe(0)
    expect(zero.zeroStockVarianceBase).toBe(80)
    expect(zero.unitCostAfter).toBe(12.5)
  })

  it("previewFxGainLoss 正确计算应付/应收汇兑收益与损失", () => {
    const payableGain = previewFxGainLoss({
      direction: "PAYABLE",
      amount: 100,
      bookRate: 7.2,
      payRate: 7.0,
    })
    expect(payableGain).toEqual({
      bookAmountBase: 720,
      paidAmountBase: 700,
      fxGainLossBase: 20,
    })

    const receivableLoss = previewFxGainLoss({
      direction: "RECEIVABLE",
      amount: 100,
      bookRate: 7.2,
      payRate: 7.0,
    })
    expect(receivableLoss).toEqual({
      bookAmountBase: 720,
      paidAmountBase: 700,
      fxGainLossBase: -20,
    })
  })
})

describe("阶段 3 第 3 站 .strict() schemas", () => {
  it("严格校验汇率、采购费用、价差调账、存货成本与对账单响应", () => {
    const rate = {
      id: 1,
      fromCurrency: "USD",
      toCurrency: "CNY",
      rate: 7.2,
      effectiveDate: "2026-12-01",
      source: "MANUAL",
      remark: null,
      status: 1,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(ExchangeRateResponseSchema.safeParse(rate).success).toBe(true)
    expect(ExchangeRateResponseSchema.safeParse({ ...rate, extra: 1 }).success).toBe(false)

    const resolved = {
      fromCurrency: "CNY",
      toCurrency: "USD",
      rate: 0.138889,
      effectiveDate: "2026-12-01",
      asOfDate: "2026-12-19",
      inverted: true,
      source: "MANUAL",
    }
    expect(ResolvedExchangeRateResponseSchema.safeParse(resolved).success).toBe(true)

    const charge = {
      id: 1,
      chargeCode: "PCC-1",
      purchaseOrderCode: "PO-1",
      receiveOrderCode: null,
      costItemType: "FREIGHT",
      allocationMethod: "BY_AMOUNT",
      capitalizable: true,
      currencyCode: "CNY",
      exchangeRate: 1,
      amount: 100,
      amountBase: 100,
      counterpartyType: "LOGISTICS",
      counterpartyCode: "LOG-1",
      generateSettlement: true,
      status: "DRAFT",
      reversedChargeCode: null,
      reason: null,
      operatorId: "u1",
      postedAt: null,
      allocations: [{ skuCode: "SKU-1", weightBasis: 1000, allocatedAmountBase: 100 }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(PurchaseCostChargeResponseSchema.safeParse(charge).success).toBe(true)
    expect(PurchaseCostChargeResponseSchema.safeParse({ ...charge, unknown: 1 }).success).toBe(
      false,
    )

    const preview = {
      purchaseOrderCode: "PO-1",
      receiveOrderCode: null,
      allocationMethod: "BY_AMOUNT",
      currencyCode: "CNY",
      exchangeRate: 1,
      amount: 100,
      amountBase: 100,
      totalWeightBasis: 1000,
      allocations: [{ skuCode: "SKU-1", weightBasis: 1000, allocatedAmountBase: 100 }],
    }
    expect(PurchaseCostChargeAllocationPreviewResponseSchema.safeParse(preview).success).toBe(true)

    const ppa = {
      id: 2,
      adjustmentCode: "PPA-1",
      purchaseOrderCode: "PO-1",
      receiveOrderCode: "RO-1",
      warehouseCode: "WH-1",
      adjustmentType: "BLUE_DEDUCTION",
      snapshotMode: "PROSPECTIVE_CURRENT",
      adjustSettlement: true,
      currencyCode: "CNY",
      exchangeRate: 1,
      totalDeltaAmount: -50,
      totalDeltaCostBase: -50,
      reasonCode: "REBATE",
      reasonDetail: "返利",
      status: "DRAFT",
      operatorId: "u1",
      postedAt: null,
      items: [
        {
          skuCode: "SKU-1",
          originalQty: 10,
          adjustQty: 10,
          deltaUnitPrice: -5,
          deltaAmount: -50,
          deltaCostBase: -50,
        },
      ],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(PurchasePriceAdjustmentResponseSchema.safeParse(ppa).success).toBe(true)

    const snap = {
      id: 1,
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      onHandQty: 10,
      totalCostBase: 100,
      movingAvgUnitCost: 10,
      lastLedgerSeq: 1,
      snapshotVersion: 1,
      projectionEpoch: 1,
      lastCostChangeAt: "2026-12-19T10:00:00",
      createdAt: "2026-12-19T10:00:00",
      updatedAt: "2026-12-19T10:00:00",
    }
    expect(InventoryCostSnapshotResponseSchema.safeParse(snap).success).toBe(true)
    expect(InventoryCostSnapshotResponseSchema.safeParse({ ...snap, bad: true }).success).toBe(
      false,
    )

    const ledger = {
      id: 1,
      ledgerCode: "CL-1",
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      ledgerSeq: 1,
      periodKey: "2026-12",
      idempotencyKey: "k1",
      entryType: "PURCHASE_INBOUND",
      sourceDocType: "INBOUND",
      sourceDocCode: "IB-1",
      reversalOfLedgerId: null,
      effectiveTargetSeq: null,
      batchAdjustCode: null,
      qtyDelta: 10,
      costDeltaBase: 100,
      unitCostApplied: 10,
      currencyCode: "CNY",
      exchangeRate: 1,
      originalAmount: 100,
      occurredAt: "2026-12-19T10:00:00",
      createdBy: "sys",
    }
    expect(InventoryCostLedgerResponseSchema.safeParse(ledger).success).toBe(true)

    expect(
      AuditChainVerificationResponseSchema.safeParse({
        warehouseCode: "WH-1",
        skuCode: "SKU-1",
        valid: true,
        recordCount: 3,
      }).success,
    ).toBe(true)

    expect(
      CostAccountingPeriodResponseSchema.safeParse({
        id: 1,
        periodKey: "2026-12",
        periodStart: "2026-12-01",
        periodEnd: "2026-12-31",
        status: "OPEN",
        closedBy: null,
        closedAt: null,
        snapshotCount: 1,
        totalInventoryValueBase: 100,
        createdAt: "2026-12-01T00:00:00",
        updatedAt: "2026-12-01T00:00:00",
      }).success,
    ).toBe(true)

    expect(
      InventoryCostAuditLogResponseSchema.safeParse({
        id: 1,
        auditCode: "AUD-1",
        warehouseCode: "WH-1",
        skuCode: "SKU-1",
        actionType: "BLUE_DEDUCTION",
        adjustmentCode: "ADJ-1",
        ledgerId: 1,
        sourceDocType: "MANUAL",
        sourceDocCode: "ADJ-1",
        beforeSnapshotJson: "{}",
        afterSnapshotJson: "{}",
        deltaQty: 0,
        deltaCostBase: -10,
        varianceAmountBase: 0,
        reasonCode: "R",
        reasonDetail: "D",
        operatorId: "u1",
        operatorName: "admin",
        traceId: "t1",
        prevHash: "0".repeat(64),
        recordHash: "a".repeat(64),
        createdAt: "2026-12-19T10:00:00",
      }).success,
    ).toBe(true)

    expect(
      PriceSnapshotDiffResponseSchema.safeParse({
        warehouseCode: "WH-1",
        skuCode: "SKU-1",
        fromEpoch: 1,
        toEpoch: 2,
        fromSnapshots: [],
        toSnapshots: [],
        fromFinalUnitCost: 10,
        toFinalUnitCost: 9,
        unitCostDiff: -1,
        fromFinalTotalCost: 100,
        toFinalTotalCost: 90,
        totalCostDiff: -10,
      }).success,
    ).toBe(true)

    const term = {
      id: 1,
      termCode: "CT-1",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
      termType: "NET_DAYS",
      netDays: 30,
      cutoffDay: null,
      paymentDay: null,
      defaultCurrency: "USD",
      creditLimitBase: 100000,
      status: 1,
    }
    expect(CounterpartyCreditTermResponseSchema.safeParse(term).success).toBe(true)

    expect(
      AgingAnalysisResponseSchema.safeParse({
        asOfDate: "2026-12-19",
        direction: "PAYABLE",
        counterpartyType: null,
        totalCount: 0,
        totalUnpaidAmountBase: 0,
        buckets: [{ bucket: "NOT_DUE", count: 0, unpaidAmountBase: 0 }],
        rows: [],
      }).success,
    ).toBe(true)

    const rec = {
      id: 1,
      statementCode: "REC-1",
      settlementOrderCode: "SET-1",
      direction: "PAYABLE",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
      counterpartyName: "供应商A",
      currencyCode: "USD",
      periodStart: "2026-12-01",
      periodEnd: "2026-12-19",
      systemAmount: 100,
      counterpartyAmount: 95,
      discrepancyAmount: 5,
      status: "DISPUTED",
      sentAt: null,
      confirmedAt: null,
      confirmedBy: null,
      remark: null,
      discrepancies: [
        {
          id: 1,
          discrepancyCode: "DISC-1",
          sourceCode: "PO-1",
          discrepancyType: "PRICE_DIFF",
          systemAmount: 100,
          counterpartyAmount: 95,
          diffAmount: 5,
          resolution: null,
          resolutionNote: null,
          generatedItemCode: null,
          resolvedBy: null,
          resolvedAt: null,
        },
      ],
    }
    expect(ReconciliationStatementResponseSchema.safeParse(rec).success).toBe(true)
  })
})

describe("阶段 3 第 3 站 API 路由与方法封装", () => {
  it("base 汇率 API 正确拼装路径与 HTTP 方法", async () => {
    const mock = stubFetchOk({ content: [], total: 0, page: 0, size: 20 })
    await listExchangeRates(0, 20, { fromCurrency: "USD", toCurrency: "CNY", status: 1 })
    expect(String(mock.mock.calls[0]?.[0])).toBe(
      "/api/base/exchange-rates?page=0&size=20&fromCurrency=USD&toCurrency=CNY&status=1",
    )

    stubFetchOk({
      fromCurrency: "USD",
      toCurrency: "CNY",
      rate: 7.2,
      effectiveDate: "2026-12-01",
      asOfDate: "2026-12-19",
      inverted: false,
      source: "MANUAL",
    })
    const res = await resolveExchangeRate("USD", "CNY", "2026-12-19")
    expect(res.rate).toBe(7.2)

    const erObj = {
      id: 9,
      fromCurrency: "USD",
      toCurrency: "CNY",
      rate: 7.25,
      effectiveDate: "2026-12-19",
      source: "MANUAL",
      status: 1,
      createdAt: "2026-12-19T10:00:00",
      updatedAt: "2026-12-19T10:00:00",
    }
    const postMock = stubFetchOk(erObj)
    await createExchangeRate({
      fromCurrency: "USD",
      toCurrency: "CNY",
      rate: 7.25,
      effectiveDate: "2026-12-19",
    })
    expect(postMock.mock.calls[0]?.[1]?.method).toBe("POST")

    const putMock = stubFetchOk(erObj)
    await updateExchangeRate(9, { rate: 7.25, effectiveDate: "2026-12-19", status: 1 })
    expect(String(putMock.mock.calls[0]?.[0])).toBe("/api/base/exchange-rates/9")
    expect(putMock.mock.calls[0]?.[1]?.method).toBe("PUT")
  })

  it("purchase 附加费用与价差调账 API 统一走 POST 动作端点", async () => {
    const emptyPage = { content: [], total: 0, page: 0, size: 20 }
    const m1 = stubFetchOk(emptyPage)
    await listPurchaseCostCharges(0, 20, { purchaseOrderCode: "PO-1" })
    expect(String(m1.mock.calls[0]?.[0])).toContain("purchaseOrderCode=PO-1")

    const chargeObj = {
      id: 1,
      chargeCode: "PCC-1",
      purchaseOrderCode: "PO-1",
      receiveOrderCode: null,
      costItemType: "FREIGHT",
      allocationMethod: "BY_AMOUNT",
      capitalizable: true,
      currencyCode: "CNY",
      exchangeRate: 1,
      amount: 10,
      amountBase: 10,
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
      generateSettlement: false,
      status: "DRAFT",
      reversedChargeCode: null,
      reason: null,
      operatorId: null,
      postedAt: null,
      allocations: [],
      createdAt: "2026-12-19T10:00:00",
      updatedAt: "2026-12-19T10:00:00",
    }
    const mPost = stubFetchOk(chargeObj)
    await createPurchaseCostCharge({
      chargeCode: "PCC-1",
      purchaseOrderCode: "PO-1",
      costItemType: "FREIGHT",
      allocationMethod: "BY_AMOUNT",
      amount: 10,
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
    })
    await postPurchaseCostCharge("PCC-1")
    await reversePurchaseCostCharge("PCC-1", { reason: "r" })
    expect(mPost.mock.calls[1]?.[1]?.method).toBe("POST")
    expect(String(mPost.mock.calls[1]?.[0])).toBe("/api/purchase-cost/charges/code/PCC-1/post")
    expect(String(mPost.mock.calls[2]?.[0])).toBe("/api/purchase-cost/charges/code/PCC-1/reverse")

    stubFetchOk({
      purchaseOrderCode: "PO-1",
      receiveOrderCode: null,
      allocationMethod: "BY_AMOUNT",
      currencyCode: "CNY",
      exchangeRate: 1,
      amount: 10,
      amountBase: 10,
      totalWeightBasis: 10,
      allocations: [],
    })
    await previewPurchaseCostCharge({
      purchaseOrderCode: "PO-1",
      allocationMethod: "BY_AMOUNT",
      amount: 10,
    })

    const m2 = stubFetchOk(emptyPage)
    await listPurchasePriceAdjustments(0, 20, { purchaseOrderCode: "PO-1" })
    expect(String(m2.mock.calls[0]?.[0])).toContain("/api/purchase-cost/adjustments?")

    const ppaObj = {
      id: 1,
      adjustmentCode: "PPA-1",
      purchaseOrderCode: "PO-1",
      receiveOrderCode: "RO-1",
      warehouseCode: "WH-1",
      adjustmentType: "BLUE_DEDUCTION",
      snapshotMode: "PROSPECTIVE_CURRENT",
      adjustSettlement: true,
      currencyCode: "CNY",
      exchangeRate: 1,
      totalDeltaAmount: -1,
      totalDeltaCostBase: -1,
      reasonCode: "R",
      reasonDetail: "D",
      status: "DRAFT",
      operatorId: null,
      postedAt: null,
      items: [],
      createdAt: "2026-12-19T10:00:00",
      updatedAt: "2026-12-19T10:00:00",
    }
    const mPpa = stubFetchOk(ppaObj)
    await createPurchasePriceAdjustment({
      adjustmentCode: "PPA-1",
      receiveOrderCode: "RO-1",
      adjustmentType: "BLUE_DEDUCTION",
      reasonCode: "R",
      reasonDetail: "D",
      items: [{ skuCode: "S1", deltaAmount: -1, deltaCostBase: -1 }],
    })
    await postPurchasePriceAdjustment("PPA-1")
    await cancelPurchasePriceAdjustment("PPA-1")
    expect(String(mPpa.mock.calls[1]?.[0])).toBe("/api/purchase-cost/adjustments/code/PPA-1/post")
    expect(String(mPpa.mock.calls[2]?.[0])).toBe("/api/purchase-cost/adjustments/code/PPA-1/cancel")
  })

  it("inventory-cost 与 settlement 对账/账期 API 路由正确", async () => {
    const emptyPage = { content: [], total: 0, page: 0, size: 20 }
    stubFetchOk(emptyPage)
    await listInventoryCostSnapshots(0, 20, { warehouseCode: "WH-1" })
    await listInventoryCostLedgers(0, 20, { periodKey: "2026-12" })
    await listInventoryCostAudits(0, 20, { skuCode: "SKU-1" })

    const execObj = {
      dryRun: true,
      adjustmentCode: "A1",
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      adjustmentType: "BLUE_DEDUCTION",
      adjustmentMode: "PROSPECTIVE_CURRENT",
      deltaQty: 0,
      deltaCostBase: -10,
      absorbedCostBase: -10,
      before: {
        onHandQty: 10,
        totalCostBase: 100,
        movingAvgUnitCost: 10,
        snapshotVersion: 1,
        projectionEpoch: 1,
      },
      after: {
        onHandQty: 10,
        totalCostBase: 90,
        movingAvgUnitCost: 9,
        snapshotVersion: 1,
        projectionEpoch: 1,
      },
    }
    expect(CostAdjustmentExecutionResponseSchema.safeParse(execObj).success).toBe(true)
    stubFetchOk(execObj)
    await applyBlueAdjustment({
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      adjustmentType: "BLUE_DEDUCTION",
      deltaCostBase: -10,
      reasonCode: "R",
      reasonDetail: "D",
      dryRun: true,
    })
    await applyManualRevaluation({
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      targetUnitCost: 9,
      reasonCode: "R",
      reasonDetail: "D",
      dryRun: true,
    })

    const rebuildObj = {
      dryRun: false,
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      checkpointPeriodKey: null,
      checkpointLedgerSeq: 0,
      replayedLedgerCount: 1,
      previousEpoch: 1,
      newEpoch: 2,
      cogsDeltaBase: 0,
      before: execObj.before,
      after: execObj.after,
    }
    expect(ProjectionRebuildResponseSchema.safeParse(rebuildObj).success).toBe(true)
    stubFetchOk(rebuildObj)
    await rebuildCostProjection({ warehouseCode: "WH-1", skuCode: "SKU-1" })

    stubFetchOk([])
    await listCostAccountingPeriods()
    stubFetchOk({
      id: 1,
      periodKey: "2026-12",
      periodStart: "2026-12-01",
      periodEnd: "2026-12-31",
      status: "CLOSED",
      closedBy: "u1",
      closedAt: "2026-12-31T23:59:59",
      snapshotCount: 1,
      totalInventoryValueBase: 90,
      createdAt: "2026-12-01T00:00:00",
      updatedAt: "2026-12-31T23:59:59",
    })
    await closeCostAccountingPeriod("2026-12")
    stubFetchOk({ warehouseCode: "WH-1", skuCode: "SKU-1", valid: true, recordCount: 1 })
    await verifyInventoryCostAuditChain("WH-1", "SKU-1")
    stubFetchOk({
      warehouseCode: "WH-1",
      skuCode: "SKU-1",
      fromEpoch: 1,
      toEpoch: 2,
      fromSnapshots: [],
      toSnapshots: [],
      fromFinalUnitCost: null,
      toFinalUnitCost: null,
      unitCostDiff: null,
      fromFinalTotalCost: null,
      toFinalTotalCost: null,
      totalCostDiff: null,
    })
    await diffPriceSnapshots("WH-1", "SKU-1", 1, 2)

    stubFetchOk(emptyPage)
    await listCreditTerms()
    await listSettlementAgingRows()
    await listReconciliationStatements()

    const termObj = {
      id: 1,
      termCode: "CT-1",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "S1",
      termType: "NET_DAYS",
      netDays: 30,
      cutoffDay: null,
      paymentDay: null,
      defaultCurrency: "CNY",
      creditLimitBase: null,
      status: 1,
    }
    stubFetchOk(termObj)
    await createCreditTerm({
      termCode: "CT-1",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "S1",
      termType: "NET_DAYS",
      netDays: 30,
    })
    await updateCreditTerm("CT-1", { termType: "NET_DAYS", netDays: 45 })

    stubFetchOk({
      asOfDate: "2026-12-19",
      direction: null,
      counterpartyType: null,
      totalCount: 0,
      totalUnpaidAmountBase: 0,
      buckets: [],
      rows: [],
    })
    await getSettlementAging({ asOfDate: "2026-12-19" })

    const recObj = {
      id: 1,
      statementCode: "REC-1",
      settlementOrderCode: "SET-1",
      direction: "PAYABLE",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "S1",
      counterpartyName: "S1",
      currencyCode: "CNY",
      periodStart: "2026-12-01",
      periodEnd: "2026-12-19",
      systemAmount: 100,
      counterpartyAmount: null,
      discrepancyAmount: 0,
      status: "DRAFT",
      sentAt: null,
      confirmedAt: null,
      confirmedBy: null,
      remark: null,
      discrepancies: [],
    }
    stubFetchOk(recObj)
    await createReconciliationStatement({ settlementOrderCode: "SET-1" })
    await sendReconciliationStatement("REC-1")
    await recordReconciliationFeedback("REC-1", { counterpartyAmount: 100 })
    await resolveReconciliationDiscrepancy("REC-1", "D1", { resolution: "REJECTED" })
    await confirmReconciliationStatement("REC-1")
    await cancelReconciliationStatement("REC-1")
    const exportMock = stubFetchOk({
      taskCode: "TASK-20261225-0001",
      type: "exporter.settlement.reconciliation",
      category: "EXPORT",
      status: "PENDING",
      paramsJson: JSON.stringify({ code: "REC-1" }),
      totalRows: 0,
      processedRows: 0,
      failedRows: 0,
      createdAt: "2026-12-25T10:00:00",
      updatedAt: "2026-12-25T10:00:00",
    })
    await exportReconciliationStatement("REC-1")
    expect(String(exportMock.mock.calls[0]?.[0])).toBe("/api/task/export")
    expect(JSON.parse(String(exportMock.mock.calls[0]?.[1]?.body))).toEqual({
      type: "exporter.settlement.reconciliation",
      paramsJson: JSON.stringify({ code: "REC-1" }),
    })
  })
})
