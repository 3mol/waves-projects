package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.OutboundOrderItemRequest
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import cc.miaooo.waves.inventory.repository.InMemoryOutboundOrderRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import com.fasterxml.jackson.databind.ObjectMapper
import java.math.BigDecimal
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest

@ExtendWith(MockitoExtension::class)
class OutboundOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var inventoryRepository: InMemoryInventoryRepository
    private lateinit var outboundOrderRepository: InMemoryOutboundOrderRepository
    private lateinit var realInventoryService: InventoryService
    private lateinit var service: OutboundOrderService

    @BeforeEach
    fun setUp() {
        inventoryRepository = InMemoryInventoryRepository()
        outboundOrderRepository = InMemoryOutboundOrderRepository()
        realInventoryService = InventoryService(
            inventoryRepository, InMemoryInventoryTransactionRepository()
        )
        service = newService(realInventoryService)
    }

    private fun newService(inventoryService: InventoryService): OutboundOrderService {
        val warehouseService = WarehouseService(InMemoryWarehouseRepository())
        warehouseService.create(CreateWarehouseRequest(code = "WH-1", name = "主仓"))
        return OutboundOrderService(
            warehouseService, inventoryService, goodsFeignClient, outboundOrderRepository, AggregateLockRegistry()
        )
    }

    /** 对真实 InventoryService 的 spy：未打桩的调用走真实实现，已打桩的调用按桩抛错（lenient，避免严格桩把合法调用当错配）。 */
    private fun lenientSpyInventory(): InventoryService = Mockito.mock(
        InventoryService::class.java,
        Mockito.withSettings()
            .spiedInstance(realInventoryService)
            .defaultAnswer(org.mockito.Answers.CALLS_REAL_METHODS)
            .lenient()
    )

    private fun stubSkus(vararg skuCodes: String) {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    private fun stock(skuCode: String) = realInventoryService.find("WH-1", skuCode)

    private fun request(code: String, vararg items: Pair<String, Int>) = CreateOutboundOrderRequest(
        outboundOrderCode = code,
        warehouseCode = "WH-1",
        sourceType = OutboundSourceType.SALES_ORDER,
        sourceCode = code,
        items = items.map { OutboundOrderItemRequest(it.first, it.second) }
    )

    private fun givenAvailable(skuCode: String, qty: Int) {
        realInventoryService.inbound("WH-1", skuCode, qty, InventoryTxType.ADJUSTMENT, "SEED", "TEST")
    }

    @Test
    fun `goods upstream business error propagates its real code instead of misreporting GOODS_NOT_FOUND`() {
        // 上游 goods 返回 code=1019（GOODS_UNAVAILABLE）——修复前 data=null 被空列表兜底吞掉，
        // 最终误报本地 GOODS_NOT_FOUND(1001)「SKU不存在」
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.error(1019, "goods 服务暂不可用")
        )

        val ex = assertThrows(BusinessException::class.java) {
            service.create(request("OB-ERR", "SKU-1" to 5))
        }

        assertThat(ex.code).isEqualTo(1019)
        assertThat(ex.message).isEqualTo("goods 服务暂不可用")
    }

    @Test
    fun `create with insufficient balance on the second item leaves no orphan lock`() {
        stubSkus("SKU-1", "SKU-2")
        givenAvailable("SKU-1", 10)
        // SKU-2 无库存记录（余额 0）

        val ex = assertThrows(BusinessException::class.java) {
            service.create(request("OB-1", "SKU-1" to 5, "SKU-2" to 5))
        }

        assertThat(ex.code).isEqualTo(BusinessException.INSUFFICIENT_AVAILABLE)
        // 第 1 项余额充足但未被锁定（两段式先整体校验），无孤儿锁、无单据
        assertThat(stock("SKU-1")!!.availableQty).isEqualTo(10)
        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(0)
        assertThat(outboundOrderRepository.findByCode("OB-1")).isNull()
    }

    @Test
    fun `lock failure mid-loop rolls back items locked before the failure`() {
        stubSkus("SKU-1", "SKU-2")
        givenAvailable("SKU-1", 10)
        givenAvailable("SKU-2", 10)
        val spyInventory = lenientSpyInventory()
        val serviceWithSpy = newService(spyInventory)
        Mockito.doThrow(BusinessException(BusinessException.INSUFFICIENT_AVAILABLE, "模拟并发锁定失败"))
            .`when`(spyInventory).lock("WH-1", "SKU-2", 5, "OB-2", "OUTBOUND_ORDER")

        assertThrows(BusinessException::class.java) {
            serviceWithSpy.create(request("OB-2", "SKU-1" to 5, "SKU-2" to 5))
        }

        // 已锁定的 SKU-1 被补偿释放（locked 归零、available 恢复），且单据未保存
        assertThat(stock("SKU-1")!!.availableQty).isEqualTo(10)
        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(0)
        assertThat(outboundOrderRepository.findByCode("OB-2")).isNull()
    }

    @Test
    fun `confirm failure on the second item rolls back the first deduction and retry does not double-deduct`() {
        stubSkus("SKU-1", "SKU-2")
        givenAvailable("SKU-1", 10)
        givenAvailable("SKU-2", 10)
        service.create(request("OB-3", "SKU-1" to 5, "SKU-2" to 5))
        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(5)

        val spyInventory = lenientSpyInventory()
        val serviceWithSpy = newService(spyInventory)
        Mockito.doThrow(BusinessException(BusinessException.INSUFFICIENT_LOCKED, "模拟并发扣减失败"))
            .`when`(spyInventory)
            .outboundFromLocked("WH-1", "SKU-2", 5, InventoryTxType.ORDER_OUTBOUND, "OB-3", "OUTBOUND_ORDER")

        assertThrows(BusinessException::class.java) { serviceWithSpy.confirm("OB-3") }

        // 第 1 项已扣减的 locked 被补偿回补，单据留在 PROCESSING、confirmedQuantity 归零 → 可安全重试
        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(5)
        assertThat(stock("SKU-2")!!.lockedQty).isEqualTo(5)
        val ob = outboundOrderRepository.findByCode("OB-3")!!
        assertThat(ob.status).isEqualTo(OutboundOrderStatus.PROCESSING)
        assertThat(ob.items[0].confirmedQuantity).isEqualTo(0)

        // 恢复真实行为后重试：第 1 项不会被重复扣减（locked 恰好归零）
        Mockito.doCallRealMethod().`when`(spyInventory)
            .outboundFromLocked("WH-1", "SKU-2", 5, InventoryTxType.ORDER_OUTBOUND, "OB-3", "OUTBOUND_ORDER")
        serviceWithSpy.confirm("OB-3")

        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(0)
        assertThat(stock("SKU-2")!!.lockedQty).isEqualTo(0)
        assertThat(stock("SKU-1")!!.availableQty).isEqualTo(5)
        assertThat(outboundOrderRepository.findByCode("OB-3")!!.status).isEqualTo(OutboundOrderStatus.CONFIRMED)
    }

    @Test
    fun `cancel failure mid-loop re-locks items released before the failure`() {
        stubSkus("SKU-1", "SKU-2")
        givenAvailable("SKU-1", 10)
        givenAvailable("SKU-2", 10)
        service.create(request("OB-4", "SKU-1" to 5, "SKU-2" to 5))

        val spyInventory = lenientSpyInventory()
        val serviceWithSpy = newService(spyInventory)
        Mockito.doThrow(BusinessException(BusinessException.INSUFFICIENT_LOCKED, "模拟并发释放失败"))
            .`when`(spyInventory).unlock("WH-1", "SKU-2", 5, "OB-4", "OUTBOUND_ORDER")

        assertThrows(BusinessException::class.java) { serviceWithSpy.cancel("OB-4") }

        // 已释放的 SKU-1 被补偿重新锁定，库存与单据状态一致（PROCESSING）后可重试
        assertThat(stock("SKU-1")!!.lockedQty).isEqualTo(5)
        assertThat(stock("SKU-1")!!.availableQty).isEqualTo(5)
        assertThat(stock("SKU-2")!!.lockedQty).isEqualTo(5)
        assertThat(outboundOrderRepository.findByCode("OB-4")!!.status).isEqualTo(OutboundOrderStatus.PROCESSING)
    }

    @Test
    fun `list filters by statuses and stats aggregates counts`() {
        stubSkus("SKU-1")
        givenAvailable("SKU-1", 20)
        service.create(request("OB-P", "SKU-1" to 2))
        service.create(request("OB-C", "SKU-1" to 3))
        service.confirm("OB-C")
        service.create(request("OB-X", "SKU-1" to 4))
        service.cancel("OB-X")

        assertThat(service.list(PageRequest.of(0, 20), null).total).isEqualTo(3)
        val confirmed = service.list(PageRequest.of(0, 20), listOf(OutboundOrderStatus.CONFIRMED))
        assertThat(confirmed.content.map { it.outboundOrderCode }).containsExactly("OB-C")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus)
            .containsEntry("PROCESSING", 1L)
            .containsEntry("CONFIRMED", 1L)
            .containsEntry("CANCELLED", 1L)
    }

    @Test
    fun `purchase return records PURCHASE_RETURN_OUT txType and forwards cost fields while confirmPartial tracks transit cost`() {
        stubSkus("SKU-1")
        val snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        val transitRepo = InMemoryTransferInTransitCostRepository()
        val costHandler = InventoryCostCommandHandler(
            ledgerRepository = InMemoryInventoryCostLedgerRepository(),
            snapshotRepository = snapshotRepo,
            priceSnapshotRepository = InMemoryInventoryCostPriceSnapshotRepository(),
            varianceRepository = InMemoryCostVarianceEntryRepository(),
            transitCostRepository = transitRepo,
            auditService = InventoryCostAuditService(InMemoryInventoryCostAuditLogRepository(), ObjectMapper()),
            aggregateLockRegistry = AggregateLockRegistry(),
        )
        val warehouseService = WarehouseService(InMemoryWarehouseRepository()).apply {
            create(CreateWarehouseRequest(code = "WH-1", name = "主仓"))
        }
        val txRepo = InMemoryInventoryTransactionRepository()
        val invService = InventoryService(InMemoryInventoryRepository(), txRepo, null, costHandler)
        val obService = OutboundOrderService(
            warehouseService, invService, goodsFeignClient, InMemoryOutboundOrderRepository(), AggregateLockRegistry(), costHandler,
        )

        invService.inbound("WH-1", "SKU-1", 10, InventoryTxType.PURCHASE_INBOUND, "IB-INIT", "INBOUND_ORDER")
        costHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-INIT",
            idempotencyKey = "IB-INIT",
            unitCostBase = BigDecimal("100.00"),
        )

        val createdRet = obService.create(
            CreateOutboundOrderRequest(
                outboundOrderCode = "OB-PR-1",
                warehouseCode = "WH-1",
                sourceType = OutboundSourceType.PURCHASE_RETURN,
                sourceCode = "PR-1",
                items = listOf(
                    OutboundOrderItemRequest(
                        skuCode = "SKU-1",
                        quantity = 2,
                        unitCostBase = BigDecimal("100.00"),
                        currencyCode = "CNY",
                        exchangeRate = BigDecimal("1.000000"),
                    ),
                ),
            ),
        )
        assertThat(createdRet.items[0].unitCostBase).isEqualByComparingTo("100.00")

        obService.confirm("OB-PR-1")
        val retTx = txRepo.listByWarehouseAndSku("WH-1", "SKU-1").first { it.referenceCode == "OB-PR-1" }
        assertThat(retTx.txType).isEqualTo(InventoryTxType.PURCHASE_RETURN_OUT)
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")!!.totalCostBase)
            .isEqualByComparingTo("800.0000")

        obService.create(
            CreateOutboundOrderRequest(
                outboundOrderCode = "OB-TR-1",
                warehouseCode = "WH-1",
                sourceType = OutboundSourceType.TRANSFER,
                sourceCode = "TO-1",
                items = listOf(OutboundOrderItemRequest("SKU-1", 4)),
            ),
        )
        obService.confirmPartial(
            code = "OB-TR-1",
            items = listOf(SkuQty("SKU-1", 3)),
            shipmentCode = "MPS-9",
            destinationWarehouseCode = "WH-2",
        )
        val transit = transitRepo.findByShipmentCodeAndSkuCode("MPS-9", "SKU-1")!!
        assertThat(transit.toWarehouseCode).isEqualTo("WH-2")
        assertThat(transit.quantity).isEqualTo(3)
        assertThat(transit.goodsCostBase).isEqualByComparingTo("300.0000")
    }
}
