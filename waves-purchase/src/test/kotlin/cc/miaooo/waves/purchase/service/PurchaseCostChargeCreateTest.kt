package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.purchase.dto.CostAllocationWeightRequest
import cc.miaooo.waves.purchase.dto.PreviewPurchaseCostChargeRequest
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import org.springframework.data.domain.PageRequest

/** 采购附加费用单的预览、创建校验与查询。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseCostChargeCreateTest {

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

    // ===============================================================================================
    // 分摊预览
    // ===============================================================================================

    @Test
    @DisplayName("分摊预览：挂采购单按金额分摊，返回权重基数与本位币金额，且不落库")
    fun shouldPreviewPoLevelAllocationByAmount() {
        fixture.createPo()

        val preview = service.previewAllocation(
            PreviewPurchaseCostChargeRequest(
                purchaseOrderCode = "PO-1",
                allocationMethod = CostAllocationMethod.BY_AMOUNT,
                amount = BigDecimal("100"),
            ),
        )

        assertThat(preview.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(preview.receiveOrderCode).isNull()
        assertThat(preview.allocationMethod).isEqualTo(CostAllocationMethod.BY_AMOUNT)
        assertThat(preview.currencyCode).isEqualTo("CNY")
        assertThat(preview.exchangeRate).isEqualByComparingTo("1")
        assertThat(preview.amount).isEqualByComparingTo("100")
        assertThat(preview.amountBase).isEqualByComparingTo("100")
        assertThat(preview.totalWeightBasis).isEqualByComparingTo("400")
        assertThat(preview.allocations.map { it.skuCode }).containsExactly("SKU-1", "SKU-2")
        assertThat(preview.allocations.map { it.weightBasis }).containsExactly(BigDecimal("200.0000"), BigDecimal("200.0000"))
        assertThat(preview.allocations.map { it.allocatedAmountBase }).containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))
        assertThat(fixture.chargeRepository.findAll()).isEmpty()
    }

    @Test
    @DisplayName("分摊预览：挂收货单时只摊到该收货单上属于该采购单的行")
    fun shouldPreviewRoLevelAllocation() {
        fixture.createPo()
        fixture.confirmReceiveOrder("RO-1", "PO-1", "SKU-1" to 6)

        val preview = service.previewAllocation(
            PreviewPurchaseCostChargeRequest(
                purchaseOrderCode = "PO-1",
                receiveOrderCode = " RO-1 ",
                allocationMethod = CostAllocationMethod.BY_QUANTITY,
                amount = BigDecimal("30"),
            ),
        )

        assertThat(preview.receiveOrderCode).isEqualTo("RO-1")
        assertThat(preview.allocations).hasSize(1)
        assertThat(preview.allocations.single().skuCode).isEqualTo("SKU-1")
        assertThat(preview.allocations.single().weightBasis).isEqualByComparingTo("6")
        assertThat(preview.allocations.single().allocatedAmountBase).isEqualByComparingTo("30")
    }

    @Test
    @DisplayName("分摊预览：按权重分摊读取自定义权重，外币金额按锁定汇率折算本位币")
    fun shouldPreviewByWeightWithForeignCurrency() {
        fixture.createPo()

        val preview = service.previewAllocation(
            PreviewPurchaseCostChargeRequest(
                purchaseOrderCode = "PO-1",
                allocationMethod = CostAllocationMethod.BY_WEIGHT,
                currencyCode = "usd",
                amount = BigDecimal("100"),
                weights = listOf(
                    CostAllocationWeightRequest("SKU-1", BigDecimal("3")),
                    CostAllocationWeightRequest("SKU-2", BigDecimal("1")),
                ),
            ),
        )

        assertThat(preview.currencyCode).isEqualTo("USD")
        assertThat(preview.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(preview.amountBase).isEqualByComparingTo("720")
        assertThat(preview.totalWeightBasis).isEqualByComparingTo("4")
        assertThat(preview.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("540.0000"), BigDecimal("180.0000"))
    }

    // ===============================================================================================
    // 创建校验
    // ===============================================================================================

    @Test
    @DisplayName("create：编码重复返回 4016")
    fun shouldRejectDuplicateCode() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))

        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_DUPLICATE) {
            service.create(fixture.chargeRequest("PCC-1"))
        }
        assertThat(fixture.chargeRepository.findAll()).hasSize(1)
    }

    @Test
    @DisplayName("create：采购单不存在返回 4003，已取消的采购单返回 4005")
    fun shouldRejectMissingOrCancelledPo() {
        assertBusinessError(BusinessException.PO_NOT_FOUND) {
            service.create(fixture.chargeRequest("PCC-1", poCode = "PO-NOPE"))
        }

        fixture.createPo(code = "PO-CANCEL", shipped = false)
        fixture.purchaseOrderService.cancel("PO-CANCEL")
        assertBusinessError(BusinessException.PO_STATUS_INVALID) {
            service.create(fixture.chargeRequest("PCC-2", poCode = "PO-CANCEL"))
        }
    }

    @Test
    @DisplayName("create：关联收货单不存在返回 4006；未确认或不属于该采购单返回 4020")
    fun shouldRejectInvalidLinkedReceiveOrder() {
        fixture.createPo(code = "PO-A")
        fixture.createPo(code = "PO-B")
        fixture.confirmReceiveOrder("RO-B", "PO-B", "SKU-1" to 1)

        assertBusinessError(BusinessException.RO_NOT_FOUND) {
            service.create(fixture.chargeRequest("PCC-1", poCode = "PO-A", roCode = "RO-NOPE"))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-2", poCode = "PO-A", roCode = "RO-B"))
        }
        // 同一采购单的收货单若仍为草稿也不可挂费用
        val draftRo = ReceiveOrder().apply {
            receiveOrderCode = "RO-DRAFT"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
            items = mutableListOf(ReceiveOrderItem("PO-A", "SKU-1", 1))
        }
        fixture.receiveOrderRepository.save(draftRo)
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-3", poCode = "PO-A", roCode = "RO-DRAFT"))
        }
        assertThat(fixture.chargeRepository.findAll()).isEmpty()
    }

    @Test
    @DisplayName("create：费用项类型为空或不在字典中返回 4020")
    fun shouldRejectInvalidCostItemType() {
        fixture.createPo()

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-1", costItemType = "  "))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-2", costItemType = "NOT_A_TYPE"))
        }
    }

    @Test
    @DisplayName("create：费用金额非正或按 4 位小数舍入后为 0 返回 4020")
    fun shouldRejectNonPositiveAmount() {
        fixture.createPo()

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-1", amount = "0"))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-2", amount = "-5"))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-3", amount = "0.00001"))
        }
    }

    @Test
    @DisplayName("create：往来方类型仅支持供应商与物流商，往来方编码不能为空")
    fun shouldRejectInvalidCounterparty() {
        fixture.createPo()

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-1", counterpartyType = CounterpartyType.CUSTOMER))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-2", counterpartyType = CounterpartyType.PLATFORM))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-3", counterpartyCode = "  "))
        }
    }

    @Test
    @DisplayName("create：权重行 SKU 重复或按权重分摊缺权重返回 4020")
    fun shouldRejectInvalidWeights() {
        fixture.createPo()

        val duplicated = listOf(
            CostAllocationWeightRequest("SKU-1", BigDecimal.ONE),
            CostAllocationWeightRequest("SKU-1", BigDecimal.TWO),
        )
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_WEIGHT, weights = duplicated))
        }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(
                fixture.chargeRequest(
                    "PCC-2",
                    allocationMethod = CostAllocationMethod.BY_WEIGHT,
                    weights = listOf(CostAllocationWeightRequest("SKU-1", BigDecimal.ONE)),
                ),
            )
        }
    }

    @Test
    @DisplayName("create：外币未传汇率时按基础数据解析并锁定；无法解析返回 9108，显式传入非正汇率返回 9109")
    fun shouldResolveForeignCurrencyRateOnCreate() {
        fixture.createPo()

        val resolved = service.create(fixture.chargeRequest("PCC-1", currencyCode = "usd"))
        assertThat(resolved.currencyCode).isEqualTo("USD")
        assertThat(resolved.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(resolved.amountBase).isEqualByComparingTo("720")

        assertBusinessError(BusinessException.EXCHANGE_RATE_NOT_FOUND) {
            service.create(fixture.chargeRequest("PCC-2", currencyCode = "EUR"))
        }
        assertBusinessError(BusinessException.EXCHANGE_RATE_INVALID) {
            service.create(fixture.chargeRequest("PCC-3", exchangeRate = BigDecimal.ZERO))
        }
        assertBusinessError(BusinessException.EXCHANGE_RATE_INVALID) {
            service.create(fixture.chargeRequest("PCC-4", exchangeRate = BigDecimal("1.5")))
        }
    }

    @Test
    @DisplayName("create：保存草稿并落一份按当时单据行算出的分摊明细，事由首尾空白被裁剪")
    fun shouldCreateDraftWithAllocations() {
        fixture.createPo()

        val created = service.create(fixture.chargeRequest("PCC-1", reason = "  头程运费  "))

        assertThat(created.id).isNotNull()
        assertThat(created.chargeCode).isEqualTo("PCC-1")
        assertThat(created.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(created.receiveOrderCode).isNull()
        assertThat(created.costItemType).isEqualTo("FREIGHT")
        assertThat(created.status).isEqualTo(PurchaseCostChargeStatus.DRAFT)
        assertThat(created.reason).isEqualTo("头程运费")
        assertThat(created.operatorId).isNull()
        assertThat(created.postedAt).isNull()
        assertThat(created.reversedChargeCode).isNull()
        assertThat(created.capitalizable).isTrue()
        assertThat(created.generateSettlement).isTrue()
        assertThat(created.amount).isEqualByComparingTo("100.0000")
        assertThat(created.amountBase).isEqualByComparingTo("100.0000")
        assertThat(created.allocations.map { it.skuCode }).containsExactly("SKU-1", "SKU-2")
        assertThat(created.allocations.map { it.allocatedAmountBase })
            .containsExactly(BigDecimal("50.0000"), BigDecimal("50.0000"))

        val persisted = fixture.chargeRepository.findByCode("PCC-1")!!
        assertThat(persisted.id).isEqualTo(created.id)
        assertThat(persisted.allocations).hasSize(2)
    }

    @Test
    @DisplayName("create：草稿不改动采购单成本，采购单仍可编辑")
    fun shouldNotTouchPoCostOnCreate() {
        fixture.createPo(shipped = false)

        service.create(fixture.chargeRequest("PCC-1"))

        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.extraCostTotalBase).isEqualByComparingTo("0")
        assertThat(po.items.map { it.allocatedExtraCostBase }).containsOnly(BigDecimal.ZERO)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.DRAFT)
    }

    // ===============================================================================================
    // 查询
    // ===============================================================================================

    @Test
    @DisplayName("getByCode：存在时返回费用单，不存在时返回 4015")
    fun shouldGetByCodeOrReject() {
        assertBusinessError(BusinessException.PURCHASE_COST_CHARGE_NOT_FOUND) { service.getByCode("PCC-X") }

        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))
        assertThat(service.getByCode("PCC-1").chargeCode).isEqualTo("PCC-1")
    }

    @Test
    @DisplayName("list：按采购单编码与状态过滤，空白过滤条件视为未传，分页按创建先后倒序")
    fun shouldListWithFiltersAndPaging() {
        fixture.createPo(code = "PO-A")
        fixture.createPo(code = "PO-B")
        service.create(fixture.chargeRequest("PCC-A1", poCode = "PO-A"))
        service.create(fixture.chargeRequest("PCC-B1", poCode = "PO-B"))
        service.create(fixture.chargeRequest("PCC-B2", poCode = "PO-B"))
        service.post("PCC-B2")

        val all = service.list(PageRequest.of(0, 10))
        assertThat(all.total).isEqualTo(3)
        assertThat(all.content.map { it.chargeCode }).containsExactly("PCC-B2", "PCC-B1", "PCC-A1")

        val ofPoA = service.list(PageRequest.of(0, 10), purchaseOrderCode = "PO-A")
        assertThat(ofPoA.content.map { it.chargeCode }).containsExactly("PCC-A1")

        val posted = service.list(PageRequest.of(0, 10), purchaseOrderCode = " PO-B ", status = PurchaseCostChargeStatus.POSTED)
        assertThat(posted.content.map { it.chargeCode }).containsExactly("PCC-B2")
        assertThat(posted.content.single().allocations).hasSize(2)

        val drafts = service.list(PageRequest.of(0, 10), status = PurchaseCostChargeStatus.DRAFT)
        assertThat(drafts.total).isEqualTo(2)

        // 空白采购单编码等同未传
        assertThat(service.list(PageRequest.of(0, 10), purchaseOrderCode = "   ").total).isEqualTo(3)

        val secondPage = service.list(PageRequest.of(1, 2))
        assertThat(secondPage.total).isEqualTo(3)
        assertThat(secondPage.content.map { it.chargeCode }).containsExactly("PCC-A1")
        assertThat(service.list(PageRequest.of(9, 2)).content).isEmpty()
    }

    @Test
    @DisplayName("stats：按状态统计费用单数量")
    fun shouldCountChargesByStatus() {
        fixture.createPo()
        service.create(fixture.chargeRequest("PCC-1"))
        service.create(fixture.chargeRequest("PCC-2"))
        service.post("PCC-2")

        val stats = service.stats()

        assertThat(stats.total).isEqualTo(2)
        assertThat(stats.byStatus[PurchaseCostChargeStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseCostChargeStatus.POSTED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseCostChargeStatus.REVERSED.name]).isEqualTo(0)
    }
}
