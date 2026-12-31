package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.dto.CostAllocationWeightRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreatePurchasePriceAdjustmentRequest
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentItemRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderItemRequest
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseCostChargeRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchasePriceAdjustmentRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseReturnRepository
import cc.miaooo.waves.purchase.repository.InMemoryReceiveOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 可控的基础数据门面 fake：字典命中集合与汇率表写死，测试不依赖真实的 waves-base。
 * 行为与 Feign 实现（开关打开时）一致，仅用于驱动业务服务的校验分支。
 */
class FakeFinanceClient(
    private val validDictCodes: Map<String, Set<String>> = emptyMap(),
    private val rates: Map<String, BigDecimal> = emptyMap(),
    override val baseCurrency: String = "CNY",
) : PurchaseBaseFinanceClient {

    override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) {
        val valid = validDictCodes[typeCode].orEmpty()
        val invalid = codes.filter { it !in valid }
        if (invalid.isNotEmpty()) {
            throw BusinessException(errorCode, "字典 $typeCode 存在无效编码: ${invalid.joinToString(", ")}")
        }
    }

    override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal {
        val from = PurchaseCostCalculator.normalizeCurrencyCode(fromCurrency)
        val to = PurchaseCostCalculator.normalizeCurrencyCode(toCurrency)
        if (from == to) {
            return PurchaseCostCalculator.IDENTITY_RATE
        }
        return rates["$from->$to"] ?: throw exchangeRateUnresolvable(from, to)
    }
}

/**
 * 采购成本单测夹具：真实内存仓储 + 真实采购 / 收货 / 退货 / 成本服务 + 记录型事件发布器，
 * 仅 goods 与 inventory 走 Mockito（由各测试类的 @Mock 传入）。
 */
class PurchaseCostFixture(
    val goodsFeignClient: GoodsFeignClient,
    val inventoryFeignClient: InventoryFeignClient,
    eventPublisherOverride: EventPublisher? = null,
) {

    val financeClient = FakeFinanceClient(
        validDictCodes = mapOf(
            PurchaseBaseFinanceClient.COST_ITEM_TYPE_DICT_TYPE to setOf("FREIGHT", "CUSTOMS_DUTY", "INSURANCE", "OTHER"),
            // EUR 在字典中但没有维护汇率，用于覆盖「币种合法但解析不到汇率」的分支
            PurchaseBaseFinanceClient.CURRENCY_DICT_TYPE to setOf("CNY", "USD", "EUR"),
        ),
        rates = mapOf("USD->CNY" to BigDecimal("7.200000")),
    )

    val purchaseOrderRepository = InMemoryPurchaseOrderRepository()
    val receiveOrderRepository = InMemoryReceiveOrderRepository()
    val chargeRepository = InMemoryPurchaseCostChargeRepository()
    val adjustmentRepository = InMemoryPurchasePriceAdjustmentRepository()

    /** 记录型发布器；仅在需要替换为异常发布器的用例中才为 null。 */
    val recordingPublisher = RecordingEventPublisher()
    val eventPublisher: EventPublisher = eventPublisherOverride ?: recordingPublisher

    val purchaseOrderService: PurchaseOrderService
    val receiveOrderService: ReceiveOrderService
    val purchaseReturnService: PurchaseReturnService
    val chargeService: PurchaseCostChargeService
    val adjustmentService: PurchasePriceAdjustmentService

    init {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        purchaseOrderService = PurchaseOrderService(
            purchaseOrderRepository, supplierService, goodsFeignClient, financeClient,
        )
        receiveOrderService = ReceiveOrderService(
            receiveOrderRepository, purchaseOrderService, supplierService, inventoryFeignClient, eventPublisher,
        )
        purchaseReturnService = PurchaseReturnService(
            InMemoryPurchaseReturnRepository(), supplierService, purchaseOrderService, receiveOrderRepository,
            goodsFeignClient, inventoryFeignClient, eventPublisher,
        )
        chargeService = PurchaseCostChargeService(
            chargeRepository, purchaseOrderService, receiveOrderRepository, eventPublisher, financeClient,
        )
        adjustmentService = PurchasePriceAdjustmentService(adjustmentRepository, receiveOrderRepository, eventPublisher)
    }

    fun stubSkus(vararg skuCodes: String) {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) }),
        )
    }

    /** 建采购单并推进到已发运（可收货）；[shipped] = false 时停留在 DRAFT。 */
    fun createPo(
        code: String = "PO-1",
        items: List<Triple<String, Int, String>> = listOf(Triple("SKU-1", 10, "20.00"), Triple("SKU-2", 5, "40.00")),
        currencyCode: String = "CNY",
        exchangeRate: BigDecimal? = null,
        taxIncluded: Boolean = false,
        taxRate: BigDecimal = BigDecimal.ZERO,
        shipped: Boolean = true,
    ): PurchaseOrder {
        stubSkus(*items.map { it.first }.toTypedArray())
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = code,
                supplierCode = "SUP-1",
                items = items.map { PurchaseOrderItemRequest(it.first, it.second, BigDecimal(it.third)) },
                currencyCode = currencyCode,
                exchangeRate = exchangeRate,
                taxIncluded = taxIncluded,
                taxRate = taxRate,
            ),
        )
        if (shipped) {
            purchaseOrderService.submit(code)
            purchaseOrderService.confirm(code)
            purchaseOrderService.ship(code)
        }
        return purchaseOrderService.findByCode(code)!!
    }

    /** 经真实收货确认流程生成一张已确认收货单（到仓成本由 ReceiveOrderService 固化）。 */
    fun confirmReceiveOrder(
        roCode: String,
        poCode: String,
        vararg items: Pair<String, Int>,
        warehouseCode: String = "WH-1",
    ) {
        Mockito.`when`(inventoryFeignClient.getWarehouseByCode(warehouseCode))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = warehouseCode)))
        Mockito.`when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        Mockito.`when`(inventoryFeignClient.confirmInboundOrder("IB-$roCode"))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        receiveOrderService.create(
            CreateReceiveOrderRequest(
                receiveOrderCode = roCode,
                supplierCode = "SUP-1",
                warehouseCode = warehouseCode,
                items = items.map { ReceiveOrderItemRequest(poCode, it.first, it.second) },
            ),
        )
        receiveOrderService.confirm(roCode)
    }

    private fun anyInboundRequest(): CreateInboundOrderRequest =
        any(CreateInboundOrderRequest::class.java) ?: CreateInboundOrderRequest(
            inboundOrderCode = "stub", warehouseCode = "stub",
            sourceType = "PURCHASE_RECEIVE", sourceCode = "stub", items = emptyList(),
        )

    fun chargeRequest(
        chargeCode: String,
        poCode: String = "PO-1",
        amount: String = "100",
        roCode: String? = null,
        allocationMethod: CostAllocationMethod = CostAllocationMethod.BY_AMOUNT,
        currencyCode: String = "CNY",
        exchangeRate: BigDecimal? = null,
        capitalizable: Boolean = true,
        generateSettlement: Boolean = true,
        counterpartyType: CounterpartyType = CounterpartyType.LOGISTICS,
        counterpartyCode: String = "LOG-1",
        costItemType: String = "FREIGHT",
        weights: List<CostAllocationWeightRequest> = emptyList(),
        reason: String? = null,
    ) = CreatePurchaseCostChargeRequest(
        chargeCode = chargeCode,
        purchaseOrderCode = poCode,
        receiveOrderCode = roCode,
        allocationMethod = allocationMethod,
        capitalizable = capitalizable,
        currencyCode = currencyCode,
        exchangeRate = exchangeRate,
        amount = BigDecimal(amount),
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        generateSettlement = generateSettlement,
        reason = reason,
        costItemType = costItemType,
        weights = weights,
    )

    fun adjustmentRequest(
        adjustmentCode: String = "PPA-1",
        roCode: String = "RO-1",
        adjustmentType: CostAdjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
        snapshotMode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
        adjustSettlement: Boolean = true,
        reasonCode: String = "SUPPLIER_DISCOUNT",
        reasonDetail: String = "供应商事后折让",
        items: List<PurchasePriceAdjustmentItemRequest> = listOf(
            PurchasePriceAdjustmentItemRequest(skuCode = "SKU-1", deltaAmount = BigDecimal("-21.20"), deltaCostBase = BigDecimal("-20")),
        ),
    ) = CreatePurchasePriceAdjustmentRequest(
        adjustmentCode = adjustmentCode,
        receiveOrderCode = roCode,
        adjustmentType = adjustmentType,
        snapshotMode = snapshotMode,
        adjustSettlement = adjustSettlement,
        reasonCode = reasonCode,
        reasonDetail = reasonDetail,
        items = items,
    )

    fun costEvents(): List<PurchaseCostAdjusted> = recordingPublisher.ofType<PurchaseCostAdjusted>()

    fun settlementEvents(): List<SettlementAdjustmentRequested> =
        recordingPublisher.ofType<SettlementAdjustmentRequested>()
}

/** 断言代码块抛出指定错误码的业务异常。 */
fun assertBusinessError(expectedCode: Int, block: () -> Unit) {
    val error = assertThrows(BusinessException::class.java, block)
    assertThat(error.code).isEqualTo(expectedCode)
}
