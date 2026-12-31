package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentItemRequest
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

/** 采购事后价差调账单：类型与符号校验、生命周期与 Outbox 事件扇出。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchasePriceAdjustmentServiceTest {

    @Mock
    private lateinit var goodsFeignClient: GoodsFeignClient

    @Mock
    private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var fixture: PurchaseCostFixture
    private lateinit var service: PurchasePriceAdjustmentService

    @BeforeEach
    fun setUp() {
        fixture = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient)
        service = fixture.adjustmentService
    }

    @AfterEach
    fun tearDown() {
        AuthContextHolder.clear()
    }

    private class FailingPublisher(override val isTransactional: Boolean) : EventPublisher {
        override fun publish(event: DomainEvent<*, *>) {
            throw IllegalStateException("kafka down")
        }
    }

    /** 默认场景：已发运采购单 + 已确认收货单 RO-1（SKU-1 × 6）。 */
    private fun givenConfirmedReceiveOrder() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        fixture.recordingPublisher.events.clear()
    }

    private fun item(
        skuCode: String = "SKU-1",
        adjustQty: Int = 0,
        deltaAmount: String = "-21.20",
        deltaCostBase: String = "-20",
    ) = PurchasePriceAdjustmentItemRequest(
        skuCode = skuCode,
        adjustQty = adjustQty,
        deltaAmount = BigDecimal(deltaAmount),
        deltaCostBase = BigDecimal(deltaCostBase),
    )

    // ===============================================================================================
    // 创建
    // ===============================================================================================

    @Test
    @DisplayName("create：蓝减调账单继承收货单的仓库与币种快照，金额规范化到 4 位小数并汇总到表头")
    fun shouldCreateBlueDeductionDraft() {
        givenConfirmedReceiveOrder()

        val created = service.create(
            fixture.adjustmentRequest(items = listOf(item(deltaAmount = "-21.2", deltaCostBase = "-20.00004"))),
        )

        assertThat(created.id).isNotNull()
        assertThat(created.adjustmentCode).isEqualTo("PPA-1")
        assertThat(created.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(created.receiveOrderCode).isEqualTo("RO-1")
        assertThat(created.warehouseCode).isEqualTo("WH-1")
        assertThat(created.adjustmentType).isEqualTo(CostAdjustmentType.BLUE_DEDUCTION)
        assertThat(created.snapshotMode).isEqualTo(CostAdjustmentMode.PROSPECTIVE_CURRENT)
        assertThat(created.adjustSettlement).isTrue()
        assertThat(created.currencyCode).isEqualTo("CNY")
        assertThat(created.exchangeRate).isEqualByComparingTo("1")
        assertThat(created.totalDeltaAmount).isEqualByComparingTo("-21.2")
        assertThat(created.totalDeltaCostBase).isEqualByComparingTo("-20")
        assertThat(created.reasonCode).isEqualTo("SUPPLIER_DISCOUNT")
        assertThat(created.reasonDetail).isEqualTo("供应商事后折让")
        assertThat(created.status).isEqualTo(PurchasePriceAdjustmentStatus.DRAFT)
        assertThat(created.operatorId).isNull()
        assertThat(created.postedAt).isNull()
        assertThat(created.items).hasSize(1)
        val item = created.items.single()
        assertThat(item.skuCode).isEqualTo("SKU-1")
        assertThat(item.originalQty).isEqualTo(6)
        assertThat(item.adjustQty).isEqualTo(0)
        assertThat(item.deltaAmount).isEqualByComparingTo("-21.2")
        assertThat(item.deltaCostBase).isEqualByComparingTo("-20")
        assertThat(item.deltaUnitPrice).isNull()
        // 草稿不产生任何事件
        assertThat(fixture.recordingPublisher.events).isEmpty()
    }

    @Test
    @DisplayName("create：红冲允许调整数量（不超过该 SKU 收货量），多行汇总且单价调整额保留 4 位小数")
    fun shouldCreateRedReversalWithQuantity() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6, "SKU-2" to 5)

        val created = service.create(
            fixture.adjustmentRequest(
                adjustmentType = CostAdjustmentType.RED_REVERSAL,
                snapshotMode = CostAdjustmentMode.RETROACTIVE_REPLAY,
                items = listOf(
                    PurchasePriceAdjustmentItemRequest("SKU-1", adjustQty = -6, deltaUnitPrice = BigDecimal("2.00005"), deltaAmount = BigDecimal("-25"), deltaCostBase = BigDecimal("-20")),
                    item(skuCode = "SKU-2", adjustQty = -2, deltaAmount = "-5", deltaCostBase = "-4"),
                ),
            ),
        )

        assertThat(created.snapshotMode).isEqualTo(CostAdjustmentMode.RETROACTIVE_REPLAY)
        assertThat(created.totalDeltaAmount).isEqualByComparingTo("-30")
        assertThat(created.totalDeltaCostBase).isEqualByComparingTo("-24")
        assertThat(created.items.map { it.originalQty }).containsExactly(6, 5)
        assertThat(created.items.map { it.adjustQty }).containsExactly(-6, -2)
        assertThat(created.items.first().deltaUnitPrice).isEqualByComparingTo("2.0001")
    }

    @Test
    @DisplayName("create：外币采购的收货单上建蓝补调账单，继承原币与锁定汇率")
    fun shouldInheritForeignCurrencyFromReceiveOrder() {
        fixture.createPo(currencyCode = "USD", exchangeRate = BigDecimal("7.2"))
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)

        val created = service.create(
            fixture.adjustmentRequest(
                adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT,
                items = listOf(item(deltaAmount = "10", deltaCostBase = "50")),
            ),
        )

        assertThat(created.currencyCode).isEqualTo("USD")
        assertThat(created.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(created.totalDeltaAmount).isEqualByComparingTo("10")
        assertThat(created.totalDeltaCostBase).isEqualByComparingTo("50")
    }

    @Test
    @DisplayName("create：编码重复返回 4019，收货单不存在返回 4006，收货单未确认返回 4020")
    fun shouldRejectDuplicateCodeAndInvalidReceiveOrder() {
        assertBusinessError(BusinessException.RO_NOT_FOUND) { service.create(fixture.adjustmentRequest()) }

        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest("PPA-1"))
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_DUPLICATE) { service.create(fixture.adjustmentRequest("PPA-1")) }

        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-DRAFT"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            items = mutableListOf(ReceiveOrderItem("PO-1", "SKU-1", 1))
        })
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) { service.create(fixture.adjustmentRequest("PPA-2", roCode = "RO-DRAFT")) }
        assertThat(fixture.adjustmentRepository.findAll()).hasSize(1)
    }

    @Test
    @DisplayName("create：人工重估类型、空明细、原因码 / 原因说明空白或超长均返回 4020")
    fun shouldRejectUnsupportedTypeAndInvalidReason() {
        givenConfirmedReceiveOrder()
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID

        assertBusinessError(invalid) {
            service.create(fixture.adjustmentRequest(adjustmentType = CostAdjustmentType.MANUAL_REVALUATION, items = listOf(item(deltaAmount = "1", deltaCostBase = "1"))))
        }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = emptyList())) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(reasonCode = "  ")) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(reasonDetail = "   ")) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(reasonCode = "X".repeat(65))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(reasonDetail = "x".repeat(501))) }
        assertThat(fixture.adjustmentRepository.findAll()).isEmpty()
    }

    @Test
    @DisplayName("create：调账明细 SKU 不在收货单中或 SKU 重复返回 4020")
    fun shouldRejectUnknownOrDuplicatedSku() {
        givenConfirmedReceiveOrder()
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID

        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(skuCode = "SKU-9")))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(), item(deltaAmount = "-1", deltaCostBase = "-1")))) }
    }

    @Test
    @DisplayName("create：蓝减要求数量调整为 0 且金额为负")
    fun shouldValidateBlueDeductionSigns() {
        givenConfirmedReceiveOrder()
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID

        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(adjustQty = -1)))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(deltaAmount = "0")))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(deltaAmount = "5")))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(deltaCostBase = "0")))) }
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(items = listOf(item(deltaCostBase = "5")))) }
    }

    @Test
    @DisplayName("create：蓝补要求数量调整为 0 且金额为正")
    fun shouldValidateBlueSupplementSigns() {
        givenConfirmedReceiveOrder()
        val supplement = fixture.adjustmentRequest(adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT, items = listOf(item(deltaAmount = "5", deltaCostBase = "5")))
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID

        service.create(supplement)

        assertBusinessError(invalid) {
            service.create(
                fixture.adjustmentRequest(
                    "PPA-2",
                    adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT,
                    items = listOf(item(adjustQty = 1, deltaAmount = "5", deltaCostBase = "5")),
                ),
            )
        }
        assertBusinessError(invalid) {
            service.create(fixture.adjustmentRequest("PPA-3", adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT, items = listOf(item(deltaAmount = "-5", deltaCostBase = "5"))))
        }
        assertBusinessError(invalid) {
            service.create(fixture.adjustmentRequest("PPA-4", adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT, items = listOf(item(deltaAmount = "5", deltaCostBase = "0"))))
        }
    }

    @Test
    @DisplayName("create：红冲要求数量调整为负且不超过收货量，金额为负")
    fun shouldValidateRedReversalSignsAndQuantity() {
        givenConfirmedReceiveOrder()
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID
        fun reversal(code: String, line: PurchasePriceAdjustmentItemRequest) =
            fixture.adjustmentRequest(code, adjustmentType = CostAdjustmentType.RED_REVERSAL, items = listOf(line))

        assertBusinessError(invalid) { service.create(reversal("PPA-1", item(adjustQty = -7))) }
        assertBusinessError(invalid) { service.create(reversal("PPA-2", item(adjustQty = Int.MIN_VALUE))) }
        assertBusinessError(invalid) { service.create(reversal("PPA-3", item(adjustQty = 0))) }
        assertBusinessError(invalid) { service.create(reversal("PPA-4", item(adjustQty = -2, deltaAmount = "0", deltaCostBase = "-1"))) }
        assertBusinessError(invalid) { service.create(reversal("PPA-5", item(adjustQty = -2, deltaAmount = "-1", deltaCostBase = "1"))) }
    }

    @Test
    @DisplayName("create：收货单上同一 SKU 的行来自多张采购单、或明细跨多张采购单时返回 4020")
    fun shouldRejectLinesSpanningMultiplePurchaseOrders() {
        fixture.createPo(code = "PO-A", items = listOf(Triple("SKU-1", 5, "10.00")))
        fixture.createPo(code = "PO-B", items = listOf(Triple("SKU-1", 5, "10.00"), Triple("SKU-2", 5, "10.00")))
        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-MIX"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            status = ReceiveOrderStatus.CONFIRMED
            items = mutableListOf(ReceiveOrderItem("PO-A", "SKU-1", 2), ReceiveOrderItem("PO-B", "SKU-1", 2), ReceiveOrderItem("PO-B", "SKU-2", 2))
        })
        val invalid = BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID

        // 同一 SKU 在收货单上分属 PO-A / PO-B
        assertBusinessError(invalid) { service.create(fixture.adjustmentRequest(roCode = "RO-MIX", items = listOf(item()))) }

        // 收货单上同一 SKU 各行币种快照不一致（历史脏数据）
        fixture.receiveOrderRepository.findByCode("RO-MIX")!!.items[0].exchangeRate = BigDecimal("7.200000")
        assertBusinessError(invalid) {
            service.create(
                fixture.adjustmentRequest(
                    roCode = "RO-MIX",
                    items = listOf(item(skuCode = "SKU-1", adjustQty = -1, deltaAmount = "-1", deltaCostBase = "-1")),
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                ),
            )
        }
    }

    @Test
    @DisplayName("create：明细分属收货单上不同采购单时返回 4020（调账单头只有一个采购单编码）")
    fun shouldRejectItemsFromDifferentPurchaseOrders() {
        fixture.createPo(code = "PO-A", items = listOf(Triple("SKU-1", 5, "10.00")))
        fixture.createPo(code = "PO-B", items = listOf(Triple("SKU-2", 5, "10.00")))
        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-MULTI"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            status = ReceiveOrderStatus.CONFIRMED
            items = mutableListOf(ReceiveOrderItem("PO-A", "SKU-1", 2), ReceiveOrderItem("PO-B", "SKU-2", 2))
        })

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.adjustmentRequest(roCode = "RO-MULTI", items = listOf(item(), item(skuCode = "SKU-2"))))
        }
    }

    // ===============================================================================================
    // 查询
    // ===============================================================================================

    @Test
    @DisplayName("getByCode：存在时返回调账单，不存在时返回 4018")
    fun shouldGetByCodeOrReject() {
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND) { service.getByCode("PPA-X") }

        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest())
        assertThat(service.getByCode("PPA-1").items).hasSize(1)
    }

    @Test
    @DisplayName("list：采购单 / 收货单 / 状态三个可空条件的全部组合返回正确结果，空白条件视为未传")
    fun shouldListWithEveryFilterCombination() {
        fixture.createPo(code = "PO-A")
        fixture.createPo(code = "PO-B")
        fixture.confirmReceiveOrder("RO-A", "PO-A", "SKU-1" to 1)
        fixture.confirmReceiveOrder("RO-B", "PO-B", "SKU-1" to 1)
        service.create(fixture.adjustmentRequest("PPA-A", roCode = "RO-A"))
        service.create(fixture.adjustmentRequest("PPA-B1", roCode = "RO-B"))
        service.create(fixture.adjustmentRequest("PPA-B2", roCode = "RO-B"))
        service.post("PPA-B2")

        val cases = listOf(
            ListCase(null, null, null, listOf("PPA-B2", "PPA-B1", "PPA-A")),
            ListCase("PO-A", null, null, listOf("PPA-A")),
            ListCase(null, "RO-B", null, listOf("PPA-B2", "PPA-B1")),
            ListCase(null, null, PurchasePriceAdjustmentStatus.POSTED, listOf("PPA-B2")),
            ListCase("PO-B", "RO-B", null, listOf("PPA-B2", "PPA-B1")),
            ListCase("PO-B", null, PurchasePriceAdjustmentStatus.DRAFT, listOf("PPA-B1")),
            ListCase(null, "RO-A", PurchasePriceAdjustmentStatus.DRAFT, listOf("PPA-A")),
            ListCase("PO-B", "RO-B", PurchasePriceAdjustmentStatus.CANCELLED, emptyList()),
        )
        for ((poCode, roCode, status, expected) in cases) {
            val page = service.list(PageRequest.of(0, 20), poCode, roCode, status)
            assertThat(page.content.map { it.adjustmentCode }).describedAs("PO=%s RO=%s status=%s", poCode, roCode, status).isEqualTo(expected)
            assertThat(page.total).isEqualTo(expected.size.toLong())
        }
        assertThat(service.list(PageRequest.of(0, 20), "   ", "  ", null).total).isEqualTo(3)
        assertThat(service.list(PageRequest.of(1, 2)).content.map { it.adjustmentCode }).containsExactly("PPA-A")
        assertThat(service.list(PageRequest.of(5, 2)).content).isEmpty()
    }

    @Test
    @DisplayName("stats：按状态统计调账单数量")
    fun shouldCountAdjustmentsByStatus() {
        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest("PPA-1"))
        service.create(fixture.adjustmentRequest("PPA-2"))
        service.post("PPA-2")

        val stats = service.stats()

        assertThat(stats.total).isEqualTo(2)
        assertThat(stats.byStatus[PurchasePriceAdjustmentStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchasePriceAdjustmentStatus.POSTED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchasePriceAdjustmentStatus.CANCELLED.name]).isEqualTo(0)
    }

    // ===============================================================================================
    // 过账与取消
    // ===============================================================================================

    @Test
    @DisplayName("post：逐明细按 仓库:SKU 发布存货成本事件，并按原币含税调账额发布应付调账事件")
    fun shouldPublishCostAndSettlementEventsOnPost() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6, "SKU-2" to 5)
        service.create(
            fixture.adjustmentRequest(
                items = listOf(item(deltaAmount = "-11.30", deltaCostBase = "-10"), item(skuCode = "SKU-2", deltaAmount = "-22.60", deltaCostBase = "-20")),
            ),
        )
        AuthContextHolder.set(AuthPrincipal(type = PrincipalType.USER, userCode = "U-1001"))

        val posted = service.post("PPA-1")

        assertThat(posted.status).isEqualTo(PurchasePriceAdjustmentStatus.POSTED)
        assertThat(posted.operatorId).isEqualTo("U-1001")
        assertThat(posted.postedAt).isNotNull()

        val costEvents = fixture.costEvents()
        assertThat(costEvents).hasSize(2)
        assertThat(costEvents[0].aggregateId).isEqualTo("WH-1:SKU-1")
        assertThat(costEvents[1].aggregateId).isEqualTo("WH-1:SKU-2")
        val payload = costEvents[0].payload
        assertThat(payload.adjustmentCode).isEqualTo("PPA-1")
        assertThat(payload.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(payload.receiveOrderCode).isEqualTo("RO-1")
        assertThat(payload.sourceInboundCode).isEqualTo("IB-RO-1")
        assertThat(payload.warehouseCode).isEqualTo("WH-1")
        assertThat(payload.skuCode).isEqualTo("SKU-1")
        assertThat(payload.adjustmentType).isEqualTo(CostAdjustmentType.BLUE_DEDUCTION)
        assertThat(payload.snapshotMode).isEqualTo(CostAdjustmentMode.PROSPECTIVE_CURRENT)
        assertThat(payload.originalBatchQty).isEqualTo(6)
        assertThat(payload.deltaQty).isEqualTo(0)
        assertThat(payload.deltaCostBase).isEqualByComparingTo("-10")
        assertThat(payload.reasonCode).isEqualTo("SUPPLIER_DISCOUNT")
        assertThat(payload.reasonDetail).isEqualTo("供应商事后折让")
        assertThat(payload.operatorId).isEqualTo("U-1001")
        assertThat(costEvents[1].payload.deltaCostBase).isEqualByComparingTo("-20")

        val settlement = fixture.settlementEvents().single()
        assertThat(settlement.aggregateId).isEqualTo("PPA-1")
        val settlementPayload = settlement.payload
        assertThat(settlementPayload.itemCode).isEqualTo("SI-PPA-PPA-1")
        assertThat(settlementPayload.direction).isEqualTo(SettlementDirection.PAYABLE)
        assertThat(settlementPayload.counterpartyType).isEqualTo(CounterpartyType.SUPPLIER)
        assertThat(settlementPayload.counterpartyCode).isEqualTo("SUP-1")
        assertThat(settlementPayload.sourceType).isEqualTo(SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT)
        assertThat(settlementPayload.sourceCode).isEqualTo("PPA-1")
        assertThat(settlementPayload.amount).isEqualByComparingTo("-33.90")
        assertThat(settlementPayload.currencyCode).isEqualTo("CNY")
        assertThat(settlementPayload.exchangeRate).isEqualByComparingTo("1")
        assertThat(settlementPayload.amountBase).isEqualByComparingTo("-33.90")
        assertThat(settlementPayload.taxAmount).isEqualByComparingTo("0")
    }

    @Test
    @DisplayName("post：红冲的数量调整与回放模式原样透传给库存侧")
    fun shouldPassThroughQuantityAndSnapshotModeOnRedReversal() {
        givenConfirmedReceiveOrder()
        service.create(
            fixture.adjustmentRequest(
                adjustmentType = CostAdjustmentType.RED_REVERSAL,
                snapshotMode = CostAdjustmentMode.RETROACTIVE_REPLAY,
                items = listOf(item(adjustQty = -6, deltaAmount = "-120", deltaCostBase = "-120")),
            ),
        )

        service.post("PPA-1")

        val payload = fixture.costEvents().single().payload
        assertThat(payload.adjustmentType).isEqualTo(CostAdjustmentType.RED_REVERSAL)
        assertThat(payload.snapshotMode).isEqualTo(CostAdjustmentMode.RETROACTIVE_REPLAY)
        assertThat(payload.originalBatchQty).isEqualTo(6)
        assertThat(payload.deltaQty).isEqualTo(-6)
        assertThat(payload.deltaCostBase).isEqualByComparingTo("-120")
    }

    @Test
    @DisplayName("post：关闭结算联动时只发存货成本事件；原币调账额为 0 时也不发应付事件")
    fun shouldSkipSettlementWhenDisabledOrAmountIsZero() {
        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest("PPA-1", adjustSettlement = false))
        service.post("PPA-1")
        assertThat(fixture.costEvents()).hasSize(1)
        assertThat(fixture.settlementEvents()).isEmpty()

        // 直接落一张原币调账额为 0 的草稿，覆盖防御性早退分支
        fixture.adjustmentRepository.save(PurchasePriceAdjustment().apply {
            adjustmentCode = "PPA-ZERO"
            purchaseOrderCode = "PO-1"
            receiveOrderCode = "RO-1"
            warehouseCode = "WH-1"
            adjustmentType = CostAdjustmentType.BLUE_DEDUCTION
            currencyCode = "CNY"
            exchangeRate = BigDecimal.ONE
            reasonCode = "R"
            reasonDetail = "D"
        })
        // PPA-ZERO 没有明细：不产生存货成本事件，也不会因原币调账额为 0 而发出应付事件
        service.post("PPA-ZERO")
        assertThat(fixture.costEvents()).hasSize(1)
        assertThat(fixture.settlementEvents()).isEmpty()
    }

    @Test
    @DisplayName("post：外币调账的本位币应付金额按锁定汇率折算")
    fun shouldConvertSettlementAmountBaseByLockedRate() {
        fixture.createPo(currencyCode = "USD", exchangeRate = BigDecimal("7.2"))
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        service.create(fixture.adjustmentRequest(items = listOf(item(deltaAmount = "-11.3", deltaCostBase = "-60"))))

        service.post("PPA-1")

        val payload = fixture.settlementEvents().single().payload
        assertThat(payload.currencyCode).isEqualTo("USD")
        assertThat(payload.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(payload.amount).isEqualByComparingTo("-11.3")
        assertThat(payload.amountBase).isEqualByComparingTo("-81.36")
    }

    @Test
    @DisplayName("post：调账单不存在返回 4018；非草稿状态（重复过账 / 已取消）返回 4017；收货单已不存在返回 4006")
    fun shouldRejectInvalidPost() {
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND) { service.post("PPA-X") }

        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest())
        fixture.receiveOrderRepository.deleteById(fixture.receiveOrderRepository.findByCode("RO-1")!!.id!!)
        assertBusinessError(BusinessException.RO_NOT_FOUND) { service.post("PPA-1") }
        assertThat(fixture.adjustmentRepository.findByCode("PPA-1")!!.status).isEqualTo(PurchasePriceAdjustmentStatus.DRAFT)

        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 4)
        service.post("PPA-1")
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.post("PPA-1") }

        service.create(fixture.adjustmentRequest("PPA-2"))
        service.cancel("PPA-2")
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.post("PPA-2") }
    }

    @Test
    @DisplayName("cancel：草稿置 CANCELLED 且不产生任何事件；非草稿状态返回 4017")
    fun shouldCancelDraftOnly() {
        givenConfirmedReceiveOrder()
        service.create(fixture.adjustmentRequest())

        val cancelled = service.cancel("PPA-1")

        assertThat(cancelled.status).isEqualTo(PurchasePriceAdjustmentStatus.CANCELLED)
        assertThat(fixture.recordingPublisher.events).isEmpty()
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.cancel("PPA-1") }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND) { service.cancel("PPA-X") }
    }

    @Test
    @DisplayName("post：直发型发布器失败只告警；事务型发布器（Outbox）失败时异常上抛")
    fun shouldHandlePublishFailureOnPost() {
        val lenient = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient, FailingPublisher(isTransactional = false))
        lenient.createPo()
        lenient.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        lenient.adjustmentService.create(lenient.adjustmentRequest())
        assertThat(lenient.adjustmentService.post("PPA-1").status).isEqualTo(PurchasePriceAdjustmentStatus.POSTED)

        // 事务型发布器一旦失败就上抛，收货确认自身也会发结算事件，因此这里直接落一张已确认收货单
        val transactional = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient, FailingPublisher(isTransactional = true))
        transactional.createPo()
        transactional.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-2"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            status = ReceiveOrderStatus.CONFIRMED
            items = mutableListOf(ReceiveOrderItem("PO-1", "SKU-1", 6))
        })
        transactional.adjustmentService.create(transactional.adjustmentRequest(roCode = "RO-2"))
        assertThrows(IllegalStateException::class.java) { transactional.adjustmentService.post("PPA-1") }
    }

    @Test
    @DisplayName("create：同一收货单上各 SKU 的币种快照不一致（跨币种历史数据）时返回 4020")
    fun shouldRejectItemsWithDifferentCurrencySnapshots() {
        fixture.createPo(code = "PO-A", items = listOf(Triple("SKU-1", 5, "10.00"), Triple("SKU-2", 5, "10.00")))
        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-FX"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            status = ReceiveOrderStatus.CONFIRMED
            items = mutableListOf(
                ReceiveOrderItem("PO-A", "SKU-1", 2),
                ReceiveOrderItem("PO-A", "SKU-2", 2).apply {
                    currencyCode = "USD"
                    exchangeRate = BigDecimal("7.200000")
                },
            )
        })

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.adjustmentRequest(roCode = "RO-FX", items = listOf(item(), item(skuCode = "SKU-2"))))
        }
        assertThat(fixture.adjustmentRepository.findAll()).isEmpty()
    }

    /** 一组列表过滤条件及其应命中的调账单（按返回顺序）。 */
    private data class ListCase(
        val poCode: String?,
        val roCode: String?,
        val status: PurchasePriceAdjustmentStatus?,
        val expected: List<String>,
    )
}
