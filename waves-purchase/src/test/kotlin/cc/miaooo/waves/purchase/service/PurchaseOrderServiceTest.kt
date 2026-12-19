package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var service: PurchaseOrderService

    @BeforeEach
    fun setUp() {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        supplierService.create(CreateSupplierRequest(code = "SUP-2", name = "供应商二"))
        service = PurchaseOrderService(
            InMemoryPurchaseOrderRepository(),
            supplierService,
            goodsFeignClient,
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    private fun createDraftPo(code: String, supplierCode: String = "SUP-1", skuCode: String = "SKU-1") {
        service.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = code,
                supplierCode = supplierCode,
                items = listOf(PurchaseOrderItemRequest(skuCode, 5, BigDecimal("12.00")))
            )
        )
    }

    @Test
    fun `stats counts purchase orders by status and list supports multi-status filtering`() {
        stubSkus("SKU-1")
        createDraftPo("PO-DRAFT")
        createDraftPo("PO-SUB")
        service.submit("PO-SUB")
        createDraftPo("PO-CONF")
        service.submit("PO-CONF")
        service.confirm("PO-CONF")
        createDraftPo("PO-SHIP")
        service.submit("PO-SHIP")
        service.confirm("PO-SHIP")
        service.ship("PO-SHIP")
        createDraftPo("PO-CANC")
        service.cancel("PO-CANC")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(5)
        assertThat(stats.byStatus[PurchaseOrderStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.SUBMITTED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CONFIRMED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.SHIPPED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CANCELLED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CLOSED.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(PurchaseOrderStatus.DRAFT, PurchaseOrderStatus.SUBMITTED),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.purchaseOrderCode })
            .containsExactlyInAnyOrder("PO-DRAFT", "PO-SUB")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(5)
    }

    @Test
    fun `updateByCode updates draft order and rejects submitted order`() {
        stubSkus("SKU-1", "SKU-2")
        createDraftPo("PO-EDIT")

        val updated = service.updateByCode(
            "PO-EDIT",
            UpdatePurchaseOrderRequest(
                supplierCode = "SUP-2",
                items = listOf(PurchaseOrderItemRequest("SKU-2", 3, BigDecimal("20.00")))
            )
        )
        assertThat(updated.supplierCode).isEqualTo("SUP-2")
        assertThat(updated.totalAmount).isEqualByComparingTo("60.00")

        service.submit("PO-EDIT")
        val ex = assertThrows(BusinessException::class.java) {
            service.updateByCode(
                "PO-EDIT",
                UpdatePurchaseOrderRequest(
                    supplierCode = "SUP-1",
                    items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal("10.00")))
                )
            )
        }
        assertThat(ex.code).isEqualTo(BusinessException.PO_STATUS_INVALID)
    }

    // —— create 校验与状态机补测 ——

    @Test
    @DisplayName("create：采购单编码重复时被拒绝")
    fun shouldRejectDuplicateCodeOnCreate() {
        stubSkus("SKU-1")
        createDraftPo("PO-DUP")

        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-DUP") }
        assertThat(e.code).isEqualTo(BusinessException.PO_CODE_DUPLICATE)
    }

    @Test
    @DisplayName("create：供应商不存在时被拒绝")
    fun shouldRejectUnknownSupplierOnCreate() {
        // 供应商校验先于 SKU 校验，无需 stub goodsFeignClient（严格桩下多余 stub 会报错）
        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-X", supplierCode = "SUP-NOPE") }
        assertThat(e.code).isEqualTo(BusinessException.SUPPLIER_NOT_FOUND)
    }

    @Test
    @DisplayName("create：SKU 不存在时被拒绝")
    fun shouldRejectUnknownSkuOnCreate() {
        stubSkus("SKU-OTHER")

        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-X") }
        assertThat(e.code).isEqualTo(BusinessException.GOODS_NOT_FOUND)
    }

    @Test
    @DisplayName("getByCode：采购单不存在时被拒绝")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows(BusinessException::class.java) { service.getByCode("PO-NOPE") }
        assertThat(e.code).isEqualTo(BusinessException.PO_NOT_FOUND)
    }

    @Test
    @DisplayName("submit/confirm/ship：前置状态不满足时被拒绝")
    fun shouldRejectInvalidStatusTransitions() {
        stubSkus("SKU-1")
        createDraftPo("PO-T")

        // DRAFT 直接 confirm 被拒（须先 submit）
        assertThrows(BusinessException::class.java) { service.confirm("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }

        service.submit("PO-T")

        // SUBMITTED 直接 ship 被拒（须先 confirm）
        assertThrows(BusinessException::class.java) { service.ship("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }

        service.confirm("PO-T")

        // CONFIRMED 再 submit 被拒（不可回退）
        assertThrows(BusinessException::class.java) { service.submit("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }
    }

    @Test
    @DisplayName("cancel：草稿与已提交可取消，已确认后被拒绝")
    fun shouldCancelOnlyDraftOrSubmitted() {
        stubSkus("SKU-1")
        createDraftPo("PO-C1")
        service.cancel("PO-C1")
        assertThat(service.getByCode("PO-C1").status).isEqualTo(PurchaseOrderStatus.CANCELLED)

        createDraftPo("PO-C2")
        service.submit("PO-C2")
        service.cancel("PO-C2")
        assertThat(service.getByCode("PO-C2").status).isEqualTo(PurchaseOrderStatus.CANCELLED)

        createDraftPo("PO-C3")
        service.submit("PO-C3")
        service.confirm("PO-C3")
        assertThrows(BusinessException::class.java) { service.cancel("PO-C3") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }
    }

    // —— 阶段 3 第 3 站：多币种含税 / 未税、汇率锁定与到仓成本 ——

    private fun serviceWithFinance(financeClient: PurchaseBaseFinanceClient): PurchaseOrderService {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        return PurchaseOrderService(InMemoryPurchaseOrderRepository(), supplierService, goodsFeignClient, financeClient)
    }

    private val usdFinanceClient = FakeFinanceClient(
        validDictCodes = mapOf(PurchaseBaseFinanceClient.CURRENCY_DICT_TYPE to setOf("CNY", "USD")),
        rates = mapOf("USD->CNY" to BigDecimal("7.200000")),
    )

    @Test
    @DisplayName("create：老接口不传新字段时表现为人民币、汇率 1、未税、零税率，未税货款等于含税总额")
    fun shouldKeepLegacyDefaultsWhenNewFieldsAbsent() {
        stubSkus("SKU-1")

        val created = service.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-LEGACY",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 5, BigDecimal("12.00"))),
            )
        )

        assertThat(created.currencyCode).isEqualTo("CNY")
        assertThat(created.exchangeRate).isEqualByComparingTo("1")
        assertThat(created.taxIncluded).isFalse()
        assertThat(created.taxRate).isEqualByComparingTo("0")
        assertThat(created.totalAmount).isEqualByComparingTo("60.00")
        assertThat(created.goodsAmountExclTax).isEqualByComparingTo("60")
        assertThat(created.taxAmount).isEqualByComparingTo("0")
        assertThat(created.extraCostTotalBase).isEqualByComparingTo("0")
        val item = created.items.single()
        assertThat(item.unitPriceExclTax).isEqualByComparingTo("12")
        assertThat(item.unitTaxAmount).isEqualByComparingTo("0")
        assertThat(item.allocatedExtraCostBase).isEqualByComparingTo("0")
        assertThat(item.landedUnitCostBase).isEqualByComparingTo("12")
    }

    @Test
    @DisplayName("create：含税录入——行总额整体剔税，未税货款 + 税额 = 含税总额，到仓成本取未税口径")
    fun shouldSplitTaxWhenPriceIsTaxIncluded() {
        stubSkus("SKU-1")

        val created = serviceWithFinance(usdFinanceClient).create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-TAX-IN",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 3, BigDecimal("113.00"))),
                taxIncluded = true,
                taxRate = BigDecimal("0.13"),
            )
        )

        assertThat(created.taxIncluded).isTrue()
        assertThat(created.taxRate).isEqualTo(BigDecimal("0.1300"))
        assertThat(created.totalAmount).isEqualByComparingTo("339.00")
        assertThat(created.goodsAmountExclTax).isEqualByComparingTo("300")
        assertThat(created.taxAmount).isEqualByComparingTo("39")
        val item = created.items.single()
        assertThat(item.unitPrice).isEqualByComparingTo("113.00")
        assertThat(item.unitPriceExclTax).isEqualByComparingTo("100")
        assertThat(item.unitTaxAmount).isEqualByComparingTo("13")
        assertThat(item.landedUnitCostBase).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("create：未税录入带税率——税额按行未税总额计算，含税总额 = 未税 + 税额")
    fun shouldAddTaxWhenPriceIsTaxExcluded() {
        stubSkus("SKU-1")

        val created = service.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-TAX-OUT",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 3, BigDecimal("100"))),
                taxRate = BigDecimal("0.13"),
            )
        )

        assertThat(created.taxIncluded).isFalse()
        assertThat(created.totalAmount).isEqualByComparingTo("339")
        assertThat(created.goodsAmountExclTax).isEqualByComparingTo("300")
        assertThat(created.taxAmount).isEqualByComparingTo("39")
        assertThat(created.items.single().unitPriceExclTax).isEqualByComparingTo("100")
        assertThat(created.items.single().unitTaxAmount).isEqualByComparingTo("13")
    }

    @Test
    @DisplayName("create：多行金额按行汇总，各行到仓单位成本独立计算")
    fun shouldAggregateLineAmountsIntoOrderTotals() {
        stubSkus("SKU-1", "SKU-2")

        val created = service.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-MULTI",
                supplierCode = "SUP-1",
                items = listOf(
                    PurchaseOrderItemRequest("SKU-1", 3, BigDecimal("1.0050")),
                    PurchaseOrderItemRequest("SKU-2", 7, BigDecimal("2.0000")),
                ),
                taxRate = BigDecimal("0.13"),
            )
        )

        // 行未税：3.0150 与 14.0000；行税额：0.3920 与 1.8200
        assertThat(created.goodsAmountExclTax).isEqualByComparingTo("17.015")
        assertThat(created.taxAmount).isEqualByComparingTo("2.212")
        assertThat(created.totalAmount).isEqualByComparingTo("19.227")
        assertThat(created.items.map { it.landedUnitCostBase })
            .containsExactly(BigDecimal("1.005000"), BigDecimal("2.000000"))
    }

    @Test
    @DisplayName("create：外币未传汇率时按当日解析并锁定 6 位小数，到仓单位成本折算为本位币")
    fun shouldLockResolvedForeignExchangeRate() {
        stubSkus("SKU-1")

        val created = serviceWithFinance(usdFinanceClient).create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-USD",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 3, BigDecimal("100.1234"))),
                currencyCode = " usd ",
            )
        )

        assertThat(created.currencyCode).isEqualTo("USD")
        assertThat(created.exchangeRate).isEqualTo(BigDecimal("7.200000"))
        // 金额保持原币
        assertThat(created.goodsAmountExclTax).isEqualByComparingTo("300.3702")
        // 100.1234 × 7.2 = 720.88848 → 6 位小数 HALF_UP
        assertThat(created.items.single().landedUnitCostBase).isEqualByComparingTo("720.888480")
    }

    @Test
    @DisplayName("create：外币显式传入汇率时优先采用并按 6 位小数锁定")
    fun shouldLockExplicitForeignExchangeRate() {
        stubSkus("SKU-1")

        val created = serviceWithFinance(usdFinanceClient).create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-USD-RATE",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal("100"))),
                currencyCode = "USD",
                exchangeRate = BigDecimal("7.1234564"),
            )
        )

        assertThat(created.exchangeRate).isEqualTo(BigDecimal("7.123456"))
        assertThat(created.items.single().landedUnitCostBase).isEqualByComparingTo("712.345600")
    }

    @Test
    @DisplayName("create：币种空白 / 不在字典、本位币汇率不为 1、外币汇率非正或解析不到、税率为负均被拒绝")
    fun shouldRejectInvalidCurrencyAndTaxInput() {
        stubSkus("SKU-1")

        fun request(code: String, currencyCode: String = "CNY", exchangeRate: BigDecimal? = null, taxRate: BigDecimal = BigDecimal.ZERO) =
            CreatePurchaseOrderRequest(
                purchaseOrderCode = code,
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal.ONE)),
                currencyCode = currencyCode,
                exchangeRate = exchangeRate,
                taxRate = taxRate,
            )

        val pricedService = serviceWithFinance(usdFinanceClient)
        val invalid = BusinessException.EXCHANGE_RATE_INVALID
        assertCode(invalid) { service.create(request("PO-1", currencyCode = "   ")) }
        assertCode(invalid) { pricedService.create(request("PO-2", currencyCode = "usdt")) }
        assertCode(invalid) { pricedService.create(request("PO-3", exchangeRate = BigDecimal("1.5"))) }
        assertCode(invalid) { pricedService.create(request("PO-4", currencyCode = "USD", exchangeRate = BigDecimal.ZERO)) }
        assertCode(invalid) { pricedService.create(request("PO-5", currencyCode = "USD", exchangeRate = BigDecimal("-1"))) }
        assertCode(BusinessException.EXCHANGE_RATE_NOT_FOUND) { service.create(request("PO-6", currencyCode = "USD")) }
        assertCode(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) {
            service.create(request("PO-7", taxRate = BigDecimal("-0.01")))
        }
        // 校验失败不留下半成品单据
        assertThat(service.findAll()).isEmpty()
    }

    @Test
    @DisplayName("updateByCode：按新的币种 / 税率 / 含税口径重算整单金额与到仓成本")
    fun shouldRecomputePricingOnUpdate() {
        stubSkus("SKU-1")
        createDraftPo("PO-EDIT-COST")

        val updated = service.updateByCode(
            "PO-EDIT-COST",
            UpdatePurchaseOrderRequest(
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 2, BigDecimal("113.00"))),
                taxIncluded = true,
                taxRate = BigDecimal("0.13"),
            ),
        )

        assertThat(updated.taxIncluded).isTrue()
        assertThat(updated.taxRate).isEqualTo(BigDecimal("0.1300"))
        assertThat(updated.totalAmount).isEqualByComparingTo("226")
        assertThat(updated.goodsAmountExclTax).isEqualByComparingTo("200")
        assertThat(updated.taxAmount).isEqualByComparingTo("26")
        assertThat(updated.items.single().unitPriceExclTax).isEqualByComparingTo("100")
        assertThat(updated.items.single().landedUnitCostBase).isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("updateByCode / cancel：采购单已分摊过账附加费用时被拒绝，避免行分摊丢失或留下孤立应付")
    fun shouldBlockEditAndCancelWhenExtraCostIsPosted() {
        stubSkus("SKU-1")
        createDraftPo("PO-POSTED-COST")
        val po = service.findByCode("PO-POSTED-COST")!!
        po.extraCostTotalBase = BigDecimal("88.8800")
        val update = UpdatePurchaseOrderRequest(supplierCode = "SUP-1", items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal.ONE)))

        assertCode(BusinessException.PO_STATUS_INVALID) { service.updateByCode("PO-POSTED-COST", update) }
        assertCode(BusinessException.PO_STATUS_INVALID) { service.cancel("PO-POSTED-COST") }
        assertThat(po.items.single().quantity).isEqualTo(5)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.DRAFT)

        po.extraCostTotalBase = BigDecimal.ZERO
        service.cancel("PO-POSTED-COST")
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.CANCELLED)
    }

    private fun assertCode(expectedCode: Int, block: () -> Unit) {
        val error = assertThrows(BusinessException::class.java, block)
        assertThat(error.code).isEqualTo(expectedCode)
    }
}
