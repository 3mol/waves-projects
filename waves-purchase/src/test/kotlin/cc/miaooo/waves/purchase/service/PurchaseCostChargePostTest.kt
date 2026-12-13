package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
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
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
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
import java.math.BigDecimal

/** 采购附加费用单过账：成本落账、已收部分切分、事件扇出与异常防线。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseCostChargePostTest {

    @Mock
    private lateinit var goodsFeignClient: GoodsFeignClient

    @Mock
    private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var fixture: PurchaseCostFixture
    private lateinit var service: PurchaseCostChargeService

    @BeforeEach
    fun setUp() {
        fixture = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient)
        service = fixture.chargeService
    }

    @AfterEach
    fun tearDown() {
        AuthContextHolder.clear()
    }

    /** 永远发布失败的发布器：用于验证事务型 / 直发型两种发布约定下的失败处理。 */
    private class FailingPublisher(override val isTransactional: Boolean) : EventPublisher {
        override fun publish(event: DomainEvent<*, *>) {
            throw IllegalStateException("kafka down")
        }
    }

    @Test
    @DisplayName("post：仅挂采购单且尚未收货——附加费摊到采购单行并重算到仓单位成本，生成应付，不发存货成本事件")
    fun shouldPostPoLevelChargeWithoutReceipt() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1", reason = "头程运费"))

        val posted = service.post("PCC-1")

        assertThat(posted.status).isEqualTo(PurchaseCostChargeStatus.POSTED)
        assertThat(posted.operatorId).isEqualTo("SYSTEM")
        assertThat(posted.postedAt).isNotNull()
        assertThat(posted.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))
        // (200 + 50) / 10 与 (200 + 50) / 5
        assertThat(po.items.map { it.landedUnitCostBase }).containsExactly(BigDecimal("25.000000"), BigDecimal("50.000000"))
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("100")
        assertThat(fixture.costEvents()).isEmpty()

        val event = fixture.settlementEvents().single()
        assertThat(event.aggregateId).isEqualTo("PCC-1")
        val payload = event.payload
        assertThat(payload.itemCode).isEqualTo("SI-PCC-PCC-1")
        assertThat(payload.direction).isEqualTo(SettlementDirection.PAYABLE)
        assertThat(payload.counterpartyType).isEqualTo(CounterpartyType.LOGISTICS)
        assertThat(payload.counterpartyCode).isEqualTo("LOG-1")
        assertThat(payload.sourceType).isEqualTo(SettlementSourceType.PURCHASE_EXTRA_COST)
        assertThat(payload.sourceCode).isEqualTo("PCC-1")
        assertThat(payload.amount).isEqualByComparingTo("100")
        assertThat(payload.currencyCode).isEqualTo("CNY")
        assertThat(payload.exchangeRate).isEqualByComparingTo("1")
        assertThat(payload.amountBase).isEqualByComparingTo("100")
        assertThat(payload.remark).contains("PCC-1").contains("FREIGHT")
    }

    @Test
    @DisplayName("post：仅挂采购单且已部分收货——已收部分切到收货单行并发存货成本事件，未收部分留在采购单行")
    fun shouldPushReceivedPortionToReceiveOrderLines() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        fixture.recordingPublisher.events.clear()
        service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY, reason = "头程运费"))

        service.post("PCC-1")

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        // 按数量：SKU-1 66.6667、SKU-2 33.3333
        assertThat(po.items.map { it.allocatedExtraCostBase })
            .containsExactly(BigDecimal("66.6667"), BigDecimal("33.3333"))
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("100")

        // 已收部分 = 66.6667 × 6 / 10 = 40.0000，加到 RO-1 的 SKU-1 行
        val roLine = fixture.receiveOrderRepository.findByCode("RO-1")!!.items.single()
        assertThat(roLine.totalCostBase).isEqualByComparingTo("160")
        assertThat(roLine.unitExtraCostBase).isEqualByComparingTo("6.666667")
        assertThat(roLine.unitLandedCostBase).isEqualByComparingTo("26.666667")

        // SKU-2 尚未收货：不发事件，附加费留在采购单行
        val event = fixture.costEvents().single()
        assertThat(event.aggregateId).isEqualTo("WH-1:SKU-1")
        val payload = event.payload
        assertThat(payload.adjustmentCode).isEqualTo("PCC-1")
        assertThat(payload.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(payload.receiveOrderCode).isEqualTo("RO-1")
        assertThat(payload.sourceInboundCode).isEqualTo("IB-RO-1")
        assertThat(payload.warehouseCode).isEqualTo("WH-1")
        assertThat(payload.skuCode).isEqualTo("SKU-1")
        assertThat(payload.adjustmentType).isEqualTo(CostAdjustmentType.BLUE_SUPPLEMENT)
        assertThat(payload.snapshotMode).isEqualTo(CostAdjustmentMode.PROSPECTIVE_CURRENT)
        assertThat(payload.originalBatchQty).isEqualTo(6)
        assertThat(payload.deltaQty).isEqualTo(0)
        assertThat(payload.deltaCostBase).isEqualByComparingTo("40")
        assertThat(payload.reasonCode).isEqualTo("PURCHASE_EXTRA_COST")
        assertThat(payload.reasonDetail).contains("PCC-1").contains("FREIGHT").contains("头程运费")
        assertThat(payload.operatorId).isEqualTo("SYSTEM")
        assertThat(fixture.settlementEvents()).hasSize(1)
    }

    @Test
    @DisplayName("post：同一 SKU 跨两张收货单整单收满时，各收货单分到的附加费之和精确等于行分摊额")
    fun shouldSplitReceivedPortionAcrossReceiveOrdersWithoutRemainder() {
        fixture.createPo(items = listOf(Triple("SKU-1", 10, "20.00")))
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        fixture.confirmReceiveOrder("RO-2", "PO-1", "SKU-1" to 4)
        service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))

        service.post("PCC-1")

        val deltasByRo = fixture.costEvents().associate { it.payload.receiveOrderCode to it.payload.deltaCostBase }
        assertThat(deltasByRo["RO-1"]).isEqualByComparingTo("60")
        assertThat(deltasByRo["RO-2"]).isEqualByComparingTo("40")
        assertThat(deltasByRo.values.sumOf { it }).isEqualByComparingTo("100")
        assertThat(roTotalCost("RO-1")).isEqualByComparingTo("180")
        assertThat(roTotalCost("RO-2")).isEqualByComparingTo("120")
    }

    @Test
    @DisplayName("post：挂收货单且可资本化——只更新该收货单行成本，不改采购单行，采购单头附加费汇总累加")
    fun shouldPostRoLevelCapitalizableCharge() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6, "SKU-2" to 5)

        service.create(
            fixture.chargeRequest("PCC-1", roCode = "RO-1", allocationMethod = CostAllocationMethod.BY_QUANTITY, amount = "33"),
        )
        service.post("PCC-1")

        // 按数量：SKU-1 33 × 6 / 11 = 18.0000，SKU-2 15.0000
        val roLines = fixture.receiveOrderRepository.findByCode("RO-1")!!.items
        assertThat(roLines.map { it.totalCostBase }).containsExactly(BigDecimal("138.0000"), BigDecimal("215.0000"))
        assertThat(roLines.map { it.unitExtraCostBase }).containsExactly(BigDecimal("3.000000"), BigDecimal("3.000000"))

        val events = fixture.costEvents()
        assertThat(events.map { "${it.aggregateId}:${it.payload.deltaCostBase}" })
            .containsExactly("WH-1:SKU-1:18.0000", "WH-1:SKU-2:15.0000")
        assertThat(events.map { it.payload.originalBatchQty }).containsExactly(6, 5)

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsOnly(BigDecimal.ZERO)
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("33")
        assertThat(fixture.settlementEvents()).hasSize(1)
    }

    @Test
    @DisplayName("post：挂收货单上存在采购单没有的 SKU 时，按数量分摊仍以数量为权重正常落账")
    fun shouldPostRoLevelChargeWhenSkuIsNotOnPo() {
        fixture.createPo()
        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-X"
            supplierCode = "SUP-1"
            warehouseCode = "WH-9"
            status = ReceiveOrderStatus.CONFIRMED
            items = mutableListOf(ReceiveOrderItem("PO-1", "SKU-1", 2), ReceiveOrderItem("PO-1", "SKU-X", 2))
        })

        service.create(fixture.chargeRequest("PCC-1", roCode = "RO-X", allocationMethod = CostAllocationMethod.BY_QUANTITY))
        val posted = service.post("PCC-1")

        assertThat(posted.allocations.map { it.skuCode }).containsExactly("SKU-1", "SKU-X")
        assertThat(posted.allocations.map { it.allocatedAmountBase }).containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))
        // SKU-X 没有货款成本基数：单位货款成本为 0，附加费成为其全部到仓成本
        val extraLine = fixture.receiveOrderRepository.findByCode("RO-X")!!.items[1]
        assertThat(extraLine.unitGoodsCostBase).isEqualByComparingTo("0")
        assertThat(extraLine.unitLandedCostBase).isEqualByComparingTo("25.000000")
        assertThat(fixture.costEvents().map { it.aggregateId }).containsExactly("WH-9:SKU-1", "WH-9:SKU-X")
    }

    @Test
    @DisplayName("post：不可资本化费用只进往来结算——不改采购单行 / 收货单行成本，也不发存货成本事件")
    fun shouldNotTouchCostWhenChargeIsNotCapitalizable() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)

        service.create(fixture.chargeRequest("PCC-1", capitalizable = false))
        service.post("PCC-1")

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsOnly(BigDecimal.ZERO)
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("0")
        assertThat(roTotalCost("RO-1")).isEqualByComparingTo("120")
        assertThat(fixture.costEvents()).isEmpty()
        assertThat(fixture.settlementEvents()).hasSize(1)
    }

    @Test
    @DisplayName("post：关闭结算联动时不发应付事件，成本落账不受影响")
    fun shouldSkipSettlementWhenDisabled() {
        fixture.createPo()

        service.create(fixture.chargeRequest("PCC-1", generateSettlement = false))
        service.post("PCC-1")

        assertThat(fixture.settlementEvents()).isEmpty()
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.extraCostTotalBase).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("post：外币费用按锁定汇率折算本位币落账，应付事件透传原币、汇率与本位币金额")
    fun shouldPostForeignCurrencyCharge() {
        fixture.createPo(currencyCode = "USD", exchangeRate = BigDecimal("7.2"))

        service.create(
            fixture.chargeRequest(
                "PCC-1",
                currencyCode = "usd",
                exchangeRate = BigDecimal("7.25"),
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                costItemType = "CUSTOMS_DUTY",
            ),
        )
        val posted = service.post("PCC-1")

        assertThat(posted.currencyCode).isEqualTo("USD")
        assertThat(posted.exchangeRate).isEqualByComparingTo("7.25")
        assertThat(posted.amount).isEqualByComparingTo("100")
        assertThat(posted.amountBase).isEqualByComparingTo("725")
        val payload = fixture.settlementEvents().single().payload
        assertThat(payload.currencyCode).isEqualTo("USD")
        assertThat(payload.exchangeRate).isEqualByComparingTo("7.25")
        assertThat(payload.amount).isEqualByComparingTo("100")
        assertThat(payload.amountBase).isEqualByComparingTo("725")
        assertThat(payload.counterpartyType).isEqualTo(CounterpartyType.SUPPLIER)
        assertThat(payload.counterpartyCode).isEqualTo("SUP-1")
    }

    @Test
    @DisplayName("post：草稿期间采购单行被编辑后，按过账时点的单据行重算分摊并替换旧明细")
    fun shouldRecalculateAllocationOnPost() {
        fixture.createPo(shipped = false)
        service.create(fixture.chargeRequest("PCC-1"))
        assertThat(fixture.chargeRepository.findByCode("PCC-1")!!.allocations).hasSize(2)

        fixture.purchaseOrderService.updateByCode(
            "PO-1",
            UpdatePurchaseOrderRequest(
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 10, BigDecimal("100.00"))),
            ),
        )
        service.post("PCC-1")

        val posted = service.getByCode("PCC-1")
        assertThat(posted.allocations.map { it.skuCode }).containsExactly("SKU-1")
        assertThat(posted.allocations.single().weightBasis).isEqualByComparingTo("1000")
        assertThat(posted.allocations.single().allocatedAmountBase).isEqualByComparingTo("100")
        // 旧行（SKU-2）已被编辑掉，不留孤儿明细
        assertThat(fixture.chargeRepository.findAll().single().allocations).hasSize(1)
    }

    @Test
    @DisplayName("post：费用单不存在返回 4015；非草稿状态（重复过账 / 红字单 / 已红冲）返回 4017")
    fun shouldRejectInvalidStatusOnPost() {
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_NOT_FOUND) { service.post("PCC-X") }

        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))
        service.post("PCC-1")
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.post("PCC-1") }

        service.reverse("PCC-1", "录错")
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.post("PCC-1") }
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.post("PCC-1-REV") }
    }

    @Test
    @DisplayName("post：草稿期间采购单被取消后不可过账，且不改动任何成本")
    fun shouldRejectPostWhenPoWasCancelled() {
        fixture.createPo(shipped = false)
        service.create(fixture.chargeRequest("PCC-1"))
        fixture.purchaseOrderService.cancel("PO-1")

        assertBusinessError(BusinessException.PO_STATUS_INVALID) { service.post("PCC-1") }

        assertThat(fixture.chargeRepository.findByCode("PCC-1")!!.status).isEqualTo(PurchaseCostChargeStatus.DRAFT)
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.items.map { it.allocatedExtraCostBase })
            .containsOnly(BigDecimal.ZERO)
    }

    @Test
    @DisplayName("post：草稿期间挂接的收货单被撤销确认后不可过账")
    fun shouldRejectPostWhenLinkedRoIsNoLongerConfirmed() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        service.create(fixture.chargeRequest("PCC-1", roCode = "RO-1"))
        fixture.receiveOrderRepository.findByCode("RO-1")!!.status = ReceiveOrderStatus.DRAFT

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) { service.post("PCC-1") }
    }

    @Test
    @DisplayName("post：过账人与事件操作人取当前登录用户，缺省为 SYSTEM")
    fun shouldUseCurrentUserAsOperator() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1", roCode = null))
        AuthContextHolder.set(AuthPrincipal(type = PrincipalType.USER, userCode = "U-1001"))

        service.post("PCC-1")

        assertThat(fixture.chargeRepository.findByCode("PCC-1")!!.operatorId).isEqualTo("U-1001")
    }

    @Test
    @DisplayName("post：直发型发布器（in-memory）发布失败只告警，不阻断过账")
    fun shouldSwallowPublishFailureWhenPublisherIsNotTransactional() {
        val failing = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient, FailingPublisher(isTransactional = false))

        failing.createPo()
        failing.chargeService.create(failing.chargeRequest("PCC-1"))

        assertThat(failing.chargeService.post("PCC-1").status).isEqualTo(PurchaseCostChargeStatus.POSTED)
        assertThat(failing.purchaseOrderService.findByCode("PO-1")!!.extraCostTotalBase).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("post：事务型发布器（Outbox）发布失败时异常上抛，由事务回滚保证状态与事件一致")
    fun shouldPropagatePublishFailureWhenPublisherIsTransactional() {
        val failing = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient, FailingPublisher(isTransactional = true))
        failing.createPo()
        failing.chargeService.create(failing.chargeRequest("PCC-1"))

        assertThrows(IllegalStateException::class.java) { failing.chargeService.post("PCC-1") }
    }

    @Test
    @DisplayName("过账后的采购单不可编辑或取消（否则行分摊会丢失），红冲后恢复可操作")
    fun shouldBlockPoEditAndCancelWhileChargeIsPosted() {
        fixture.createPo(shipped = false)
        service.create(fixture.chargeRequest("PCC-1"))
        service.post("PCC-1")

        val update = UpdatePurchaseOrderRequest(supplierCode = "SUP-1", items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal.ONE)))
        assertBusinessError(BusinessException.PO_STATUS_INVALID) { fixture.purchaseOrderService.updateByCode("PO-1", update) }
        assertBusinessError(BusinessException.PO_STATUS_INVALID) { fixture.purchaseOrderService.cancel("PO-1") }

        service.reverse("PCC-1", "重新录入")

        fixture.purchaseOrderService.cancel("PO-1")
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.status).isEqualTo(PurchaseOrderStatus.CANCELLED)
    }

    @Test
    @DisplayName("post：挂收货单且同一 SKU 有多行时，各行的分摊额合并为一条存货成本事件")
    fun shouldMergeSameSkuLinesOnRoLevelCharge() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 2, "SKU-1" to 3)
        service.create(fixture.chargeRequest("PCC-1", roCode = "RO-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))

        service.post("PCC-1")

        assertThat(fixture.costEvents()).hasSize(1)
        val payload = fixture.costEvents().single().payload
        assertThat(payload.skuCode).isEqualTo("SKU-1")
        assertThat(payload.deltaCostBase).isEqualByComparingTo("100")
        assertThat(payload.originalBatchQty).isEqualTo(5)
        // 分摊：100 × 2 / 5 = 40.0000，末行吞尾差 60.0000；叠加各自的货款成本 40.0000 / 60.0000
        assertThat(fixture.receiveOrderRepository.findByCode("RO-1")!!.items.map { it.totalCostBase })
            .containsExactly(BigDecimal("80.0000"), BigDecimal("120.0000"))
    }

    @Test
    @DisplayName("post：挂收货单按金额分摊时，未税货款为 0 的行分不到金额，也不为其发事件")
    fun shouldSkipZeroAllocationSkuOnRoLevelCharge() {
        fixture.createPo(items = listOf(Triple("SKU-1", 5, "10.00"), Triple("SKU-2", 5, "0.00")))
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 5, "SKU-2" to 5)
        service.create(fixture.chargeRequest("PCC-1", roCode = "RO-1"))

        val posted = service.post("PCC-1")

        assertThat(posted.allocations.map { it.allocatedAmountBase }).containsExactly(BigDecimal("100.0000"), BigDecimal("0.0000"))
        assertThat(fixture.costEvents().map { it.payload.skuCode }).containsExactly("SKU-1")
        assertThat(fixture.receiveOrderRepository.findByCode("RO-1")!!.items.map { it.totalCostBase })
            .containsExactly(BigDecimal("150.0000"), BigDecimal("0.0000"))
    }

    @Test
    @DisplayName("post：采购单行显示已收货但查不到已确认收货单时，附加费只留在采购单行、不切分")
    fun shouldSkipReceivedPortionWhenNoConfirmedReceiveOrderExists() {
        fixture.createPo()
        // 直接把采购单行已收量置为非 0，模拟收货单被清理后的存量数据
        fixture.purchaseOrderService.findByCode("PO-1")!!.items[0].receivedQuantity = 6
        service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))

        service.post("PCC-1")

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items[0].allocatedExtraCostBase).isEqualByComparingTo("66.6667")
        assertThat(fixture.costEvents()).isEmpty()
    }

    @Test
    @DisplayName("create：收货单编码与事由全为空白时按未填写处理；不传基础数据门面时默认使用空实现")
    fun shouldTreatBlankReceiveOrderCodeAndReasonAsAbsent() {
        fixture.createPo()
        val defaultClientService = PurchaseCostChargeService(
            fixture.chargeRepository, fixture.purchaseOrderService, fixture.receiveOrderRepository, fixture.eventPublisher,
        )

        val created = defaultClientService.create(fixture.chargeRequest("PCC-1", roCode = "   ", reason = "   "))

        assertThat(created.receiveOrderCode).isNull()
        assertThat(created.reason).isNull()
        assertThat(defaultClientService.post("PCC-1").status).isEqualTo(PurchaseCostChargeStatus.POSTED)
    }

    private fun roTotalCost(roCode: String): BigDecimal =
        fixture.receiveOrderRepository.findByCode(roCode)!!.items.single().totalCostBase
}
