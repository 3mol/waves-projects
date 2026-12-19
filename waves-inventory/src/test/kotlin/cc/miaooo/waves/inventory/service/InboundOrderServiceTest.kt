package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.InboundOrderItemRequest
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInboundOrderRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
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
class InboundOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var service: InboundOrderService
    private lateinit var inboundOrderRepository: InMemoryInboundOrderRepository

    @BeforeEach
    fun setUp() {
        inboundOrderRepository = InMemoryInboundOrderRepository()
        val warehouseService = WarehouseService(InMemoryWarehouseRepository())
        warehouseService.create(CreateWarehouseRequest(code = "WH-1", name = "主仓"))
        service = InboundOrderService(
            warehouseService,
            InventoryService(
                InMemoryInventoryRepository(), InMemoryInventoryTransactionRepository()
            ),
            goodsFeignClient,
            inboundOrderRepository
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    private fun request(code: String, vararg items: Pair<String, Int>) = CreateInboundOrderRequest(
        inboundOrderCode = code,
        warehouseCode = "WH-1",
        sourceType = InboundSourceType.MANUAL,
        sourceCode = code,
        items = items.map { InboundOrderItemRequest(it.first, it.second) }
    )

    @Test
    fun `goods upstream business error propagates its real code instead of misreporting GOODS_NOT_FOUND`() {
        // 上游 goods 返回 code=1019——修复前 data=null 被空列表兜底吞掉，
        // 所有 SKU 被判定「不存在」而误报 GOODS_NOT_FOUND(1001)
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.error(1019, "goods 服务暂不可用")
        )

        val ex = assertThrows(BusinessException::class.java) {
            service.create(request("IB-ERR", "SKU-1" to 5))
        }

        assertThat(ex.code).isEqualTo(1019)
        assertThat(ex.message).isEqualTo("goods 服务暂不可用")
        assertThat(inboundOrderRepository.findByCode("IB-ERR")).isNull()
    }

    @Test
    fun `unknown sku still reports GOODS_NOT_FOUND locally`() {
        stubSkus("SKU-1")

        val ex = assertThrows(BusinessException::class.java) {
            service.create(request("IB-1", "SKU-1" to 5, "SKU-9" to 5))
        }

        assertThat(ex.code).isEqualTo(BusinessException.GOODS_NOT_FOUND)
        assertThat(ex.message).contains("SKU-9")
    }

    @Test
    fun `list filters by statuses and stats aggregates counts including manual extra`() {
        stubSkus("SKU-1")
        service.create(request("IB-M1", "SKU-1" to 2))
        service.create(request("IB-M2", "SKU-1" to 3))
        service.confirm("IB-M2")
        service.create(
            CreateInboundOrderRequest(
                inboundOrderCode = "IB-PR1",
                warehouseCode = "WH-1",
                sourceType = InboundSourceType.PURCHASE_RECEIVE,
                sourceCode = "RO-1",
                items = listOf(InboundOrderItemRequest("SKU-1", 4)),
            )
        )

        val all = service.list(PageRequest.of(0, 20), null)
        assertThat(all.total).isEqualTo(3)

        val processing = service.list(PageRequest.of(0, 20), listOf(InboundOrderStatus.PROCESSING))
        assertThat(processing.content.map { it.inboundOrderCode }).containsExactlyInAnyOrder("IB-M1", "IB-PR1")

        val multi = service.list(
            PageRequest.of(0, 20),
            listOf(InboundOrderStatus.PROCESSING, InboundOrderStatus.CONFIRMED),
        )
        assertThat(multi.total).isEqualTo(3)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus).containsEntry("PROCESSING", 2L).containsEntry("CONFIRMED", 1L)
        assertThat(stats.extra).containsEntry("manual", 2L)
    }

    @Test
    fun `confirm purchase receive forwards cost fields to inventory cost snapshot`() {
        stubSkus("SKU-COST")
        val snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        val costHandler = InventoryCostCommandHandler(
            ledgerRepository = InMemoryInventoryCostLedgerRepository(),
            snapshotRepository = snapshotRepo,
            priceSnapshotRepository = InMemoryInventoryCostPriceSnapshotRepository(),
            varianceRepository = InMemoryCostVarianceEntryRepository(),
            transitCostRepository = InMemoryTransferInTransitCostRepository(),
            auditService = InventoryCostAuditService(InMemoryInventoryCostAuditLogRepository(), ObjectMapper()),
            aggregateLockRegistry = AggregateLockRegistry(),
        )
        val warehouseService = WarehouseService(InMemoryWarehouseRepository()).apply {
            create(CreateWarehouseRequest(code = "WH-1", name = "主仓"))
        }
        val ibService = InboundOrderService(
            warehouseService,
            InventoryService(InMemoryInventoryRepository(), InMemoryInventoryTransactionRepository(), null, costHandler),
            goodsFeignClient,
            InMemoryInboundOrderRepository(),
            costHandler,
        )

        val created = ibService.create(
            CreateInboundOrderRequest(
                inboundOrderCode = "IB-COST-1",
                warehouseCode = "WH-1",
                sourceType = InboundSourceType.PURCHASE_RECEIVE,
                sourceCode = "RO-COST-1",
                items = listOf(
                    InboundOrderItemRequest(
                        skuCode = "SKU-COST",
                        quantity = 5,
                        unitCostBase = BigDecimal("88.500000"),
                        totalCostBase = BigDecimal("442.5000"),
                        currencyCode = "USD",
                        exchangeRate = BigDecimal("7.200000"),
                    ),
                ),
            ),
        )
        assertThat(created.items[0].totalCostBase).isEqualByComparingTo("442.5000")
        assertThat(created.items[0].currencyCode).isEqualTo("USD")

        ibService.confirm("IB-COST-1")
        val snap = snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-COST")!!
        assertThat(snap.onHandQty).isEqualTo(5)
        assertThat(snap.totalCostBase).isEqualByComparingTo("442.5000")
        assertThat(snap.movingAvgUnitCost).isEqualByComparingTo("88.500000")
    }
}
