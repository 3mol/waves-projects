package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

/** 采购附加费用单红冲：红字单生成、成本对称减扣与事件扇出。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseCostChargeReverseTest {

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

    private class FailingPublisher(override val isTransactional: Boolean) : EventPublisher {
        override fun publish(event: DomainEvent<*, *>) {
            throw IllegalStateException("kafka down")
        }
    }

    /** 仅在发布红冲事件（聚合 ID 以 -REV 结尾）时失败的事务型发布器。 */
    private class FailingOnReversePublisher : EventPublisher {
        override val isTransactional: Boolean = true

        override fun publish(event: DomainEvent<*, *>) {
            if (event.aggregateId.toString().endsWith("-REV")) {
                throw IllegalStateException("outbox down")
            }
        }
    }

    @Test
    @DisplayName("reverse：仅挂采购单且未收货——生成红字费用单、原单置 REVERSED，采购单行成本与应付对称冲回")
    fun shouldReversePoLevelCharge() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1", reason = "头程运费"))
        service.post("PCC-1")
        fixture.recordingPublisher.events.clear()

        val reversed = service.reverse("PCC-1", "  运费录错  ")

        assertThat(reversed.chargeCode).isEqualTo("PCC-1")
        assertThat(reversed.status).isEqualTo(PurchaseCostChargeStatus.REVERSED)
        assertThat(reversed.reversedChargeCode).isEqualTo("PCC-1-REV")
        // 原单保留过账时的金额与事由，不被红冲改写
        assertThat(reversed.amount).isEqualByComparingTo("100")
        assertThat(reversed.reason).isEqualTo("头程运费")
        assertThat(reversed.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))

        val redLetter = service.getByCode("PCC-1-REV")
        assertThat(redLetter.status).isEqualTo(PurchaseCostChargeStatus.POSTED)
        assertThat(redLetter.reversedChargeCode).isEqualTo("PCC-1")
        assertThat(redLetter.amount).isEqualByComparingTo("-100")
        assertThat(redLetter.amountBase).isEqualByComparingTo("-100")
        assertThat(redLetter.reason).isEqualTo("运费录错")
        assertThat(redLetter.operatorId).isEqualTo("SYSTEM")
        assertThat(redLetter.postedAt).isNotNull()
        assertThat(redLetter.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(redLetter.costItemType).isEqualTo("FREIGHT")
        assertThat(redLetter.allocationMethod).isEqualTo(CostAllocationMethod.BY_AMOUNT)
        assertThat(redLetter.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("-50.0000"), BigDecimal("-50.0000"))

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsExactly(BigDecimal("0.0000"), BigDecimal("0.0000"))
        assertThat(po.items.map { it.landedUnitCostBase }).containsExactly(BigDecimal("20.000000"), BigDecimal("40.000000"))
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("0")

        // 未收货：没有存货成本事件，只有负数应付
        assertThat(fixture.costEvents()).isEmpty()
        val event = fixture.settlementEvents().single()
        assertThat(event.aggregateId).isEqualTo("PCC-1-REV")
        val payload = event.payload
        assertThat(payload.itemCode).isEqualTo("SI-PCC-PCC-1-REV")
        assertThat(payload.sourceType).isEqualTo(SettlementSourceType.PURCHASE_EXTRA_COST)
        assertThat(payload.sourceCode).isEqualTo("PCC-1-REV")
        assertThat(payload.amount).isEqualByComparingTo("-100")
        assertThat(payload.amountBase).isEqualByComparingTo("-100")
    }

    @Test
    @DisplayName("reverse：过账后新增的收货也参与冲回——各收货单按实收比例减回，合计精确等于行分摊额")
    fun shouldReverseAcrossReceiveOrdersConfirmedAfterPosting() {
        fixture.createPo(items = listOf(Triple("SKU-1", 10, "20.00")))
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))
        service.post("PCC-1")
        assertThat(roTotalCost("RO-1")).isEqualByComparingTo("180")
        // 最后一笔收货继承采购单行剩余的 40 附加费
        fixture.confirmReceiveOrder("RO-2", "PO-1", "SKU-1" to 4)
        assertThat(roTotalCost("RO-2")).isEqualByComparingTo("120")
        fixture.recordingPublisher.events.clear()

        service.reverse("PCC-1", "整单冲回")

        assertThat(roTotalCost("RO-1")).isEqualByComparingTo("120")
        assertThat(roTotalCost("RO-2")).isEqualByComparingTo("80")
        val events = fixture.costEvents()
        assertThat(events.map { it.payload.adjustmentType }).containsOnly(CostAdjustmentType.BLUE_DEDUCTION)
        assertThat(events.map { "${it.payload.receiveOrderCode}:${it.payload.deltaCostBase}" })
            .containsExactly("RO-1:-60.0000", "RO-2:-40.0000")
        assertThat(events.map { it.payload.reasonCode }).containsOnly("PURCHASE_EXTRA_COST_REVERSED")
        assertThat(events.map { it.payload.reasonDetail }).allMatch { it.contains("红冲") && it.contains("整单冲回") }
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.items.single().allocatedExtraCostBase)
            .isEqualByComparingTo("0")
    }

    @Test
    @DisplayName("reverse：部分收货场景只冲回已切到收货单行的部分，采购单行分摊归零")
    fun shouldReversePartialReceiptCharge() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)
        service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))
        service.post("PCC-1")
        fixture.recordingPublisher.events.clear()

        service.reverse("PCC-1", "金额录错")

        val roLine = fixture.receiveOrderRepository.findByCode("RO-1")!!.items.single()
        assertThat(roLine.totalCostBase).isEqualByComparingTo("120")
        assertThat(roLine.unitExtraCostBase).isEqualByComparingTo("0")
        assertThat(roLine.unitLandedCostBase).isEqualByComparingTo("20.000000")
        val event = fixture.costEvents().single()
        assertThat(event.payload.deltaCostBase).isEqualByComparingTo("-40")
        assertThat(event.payload.originalBatchQty).isEqualTo(6)
        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsOnly(BigDecimal("0.0000"))
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("0")
    }

    @Test
    @DisplayName("reverse：挂收货单的费用按原分摊逐行取负冲回收货单行成本，采购单头汇总同步减回")
    fun shouldReverseRoLevelCharge() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6, "SKU-2" to 5)
        service.create(
            fixture.chargeRequest("PCC-1", roCode = "RO-1", allocationMethod = CostAllocationMethod.BY_QUANTITY, amount = "33"),
        )
        service.post("PCC-1")
        fixture.recordingPublisher.events.clear()

        service.reverse("PCC-1", "重复录入")

        val roLines = fixture.receiveOrderRepository.findByCode("RO-1")!!.items
        assertThat(roLines.map { it.totalCostBase }).containsExactly(BigDecimal("120.0000"), BigDecimal("200.0000"))
        assertThat(roLines.map { it.unitLandedCostBase }).containsExactly(BigDecimal("20.000000"), BigDecimal("40.000000"))
        assertThat(fixture.costEvents().map { "${it.aggregateId}:${it.payload.deltaCostBase}" })
            .containsExactly("WH-1:SKU-1:-18.0000", "WH-1:SKU-2:-15.0000")
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.extraCostTotalBase).isEqualByComparingTo("0")
    }

    @Test
    @DisplayName("reverse：不可资本化费用不触碰任何成本；原采购单已取消时仍可红冲冲回应付")
    fun shouldReverseNonCapitalizableChargeOfCancelledPo() {
        fixture.createPo(shipped = false)
        service.create(fixture.chargeRequest("PCC-1", capitalizable = false))
        service.post("PCC-1")
        // 不可资本化费用不影响取消守卫
        fixture.purchaseOrderService.cancel("PO-1")
        fixture.recordingPublisher.events.clear()

        service.reverse("PCC-1", "取消采购")

        assertThat(service.getByCode("PCC-1").status).isEqualTo(PurchaseCostChargeStatus.REVERSED)
        assertThat(fixture.costEvents()).isEmpty()
        assertThat(fixture.settlementEvents().single().payload.amount).isEqualByComparingTo("-100")
    }

    @Test
    @DisplayName("reverse：费用单不存在返回 4015；草稿、已红冲的原单、红字单返回 4017；原因为空白返回 4020")
    fun shouldRejectInvalidReverse() {
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_NOT_FOUND) { service.reverse("PCC-X", "原因") }

        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.reverse("PCC-1", "原因") }

        service.post("PCC-1")
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.reverse("PCC-1", "   ")
        }
        // 校验失败不产生任何副作用
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.extraCostTotalBase).isEqualByComparingTo("100")
        assertThat(fixture.chargeRepository.findByCode("PCC-1")!!.status).isEqualTo(PurchaseCostChargeStatus.POSTED)

        service.reverse("PCC-1", "原因")
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.reverse("PCC-1", "再次红冲") }
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID) { service.reverse("PCC-1-REV", "红字再冲") }
        // 红冲不会重复落红字单
        assertThat(fixture.chargeRepository.findAll().map { it.chargeCode }).containsExactly("PCC-1", "PCC-1-REV")
    }

    @Test
    @DisplayName("reverse：红字单编码已被占用时返回 4016，且不改动原单")
    fun shouldRejectWhenRedLetterCodeAlreadyExists() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1-REV"))
        service.create(fixture.chargeRequest("PCC-1"))
        service.post("PCC-1")

        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_DUPLICATE) { service.reverse("PCC-1", "原因") }

        assertThat(fixture.chargeRepository.findByCode("PCC-1")!!.status).isEqualTo(PurchaseCostChargeStatus.POSTED)
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.extraCostTotalBase).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("reverse：直发型发布器失败只告警；事务型发布器（Outbox）失败时异常上抛")
    fun shouldHandlePublishFailureOnReverse() {
        val lenient = newFixtureWith(FailingPublisher(isTransactional = false))
        lenient.createPo()
        lenient.chargeService.create(lenient.chargeRequest("PCC-1"))
        lenient.chargeService.post("PCC-1")
        assertThat(lenient.chargeService.reverse("PCC-1", "原因").status)
            .isEqualTo(PurchaseCostChargeStatus.REVERSED)

        val transactional = newFixtureWith(FailingOnReversePublisher())
        transactional.createPo()
        transactional.chargeService.create(transactional.chargeRequest("PCC-1"))
        transactional.chargeService.post("PCC-1")
        assertThrows(IllegalStateException::class.java) { transactional.chargeService.reverse("PCC-1", "原因") }
    }


    @Test
    @DisplayName("reverse：采购单行与费用单分摊明细数量不一致（存量脏数据）时返回 4020，不会下标越界")
    fun shouldRejectWhenPoLinesMismatchAllocations() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))
        service.post("PCC-1")
        // 绕过编辑守卫直接给采购单追加一行，模拟历史脏数据
        fixture.purchaseOrderService.findByCode("PO-1")!!.items += PurchaseOrderItem("SKU-3", 1, BigDecimal.ONE)

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) { service.reverse("PCC-1", "原因") }

        assertThat(service.getByCode("PCC-1").status).isEqualTo(PurchaseCostChargeStatus.POSTED)
    }

    private fun newFixtureWith(publisher: EventPublisher) =
        PurchaseCostFixture(goodsFeignClient, inventoryFeignClient, publisher)

    private fun roTotalCost(roCode: String): BigDecimal =
        fixture.receiveOrderRepository.findByCode(roCode)!!.items.single().totalCostBase
}
