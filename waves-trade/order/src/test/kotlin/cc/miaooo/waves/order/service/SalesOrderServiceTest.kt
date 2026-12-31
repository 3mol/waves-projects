package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.order.entity.FulfillmentItem
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.InMemoryFulfillmentOrderRepository
import cc.miaooo.waves.order.repository.InMemorySalesOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

@ExtendWith(MockitoExtension::class)
class SalesOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient
    @Mock private lateinit var fulfillmentOrderService: FulfillmentOrderService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var salesOrderRepository: InMemorySalesOrderRepository
    private lateinit var fulfillmentOrderRepository: InMemoryFulfillmentOrderRepository
    private lateinit var service: SalesOrderService

    @BeforeEach
    fun setUp() {
        salesOrderRepository = InMemorySalesOrderRepository()
        fulfillmentOrderRepository = InMemoryFulfillmentOrderRepository()
        service = SalesOrderService(salesOrderRepository, goodsFeignClient, fulfillmentOrderService, eventPublisher)
    }

    private fun saveSalesOrder(code: String, status: SalesOrderStatus): SalesOrder {
        val order = SalesOrder().apply {
            salesOrderCode = code
            platformOrderNo = "PO-$code"
            this.status = status
            totalAmount = BigDecimal("100.00")
            items = mutableListOf(SalesOrderItem("PSKU-1", "SKU-1", 10, BigDecimal("10.00")))
        }
        return salesOrderRepository.save(order)
    }

    private fun saveFulfillment(code: String, salesOrderCode: String, status: FulfillmentStatus): FulfillmentOrder {
        val f = FulfillmentOrder().apply {
            fulfillmentOrderCode = code
            this.salesOrderCode = salesOrderCode
            warehouseCode = "WH-1"
            this.status = status
            items = mutableListOf(FulfillmentItem("SKU-1", 10))
        }
        return fulfillmentOrderRepository.save(f)
    }

    @Test
    fun `SHIPPED plus CANCELLED mixed fulfillments transition SO into SHIPPED and fire receivable exactly once`() {
        saveSalesOrder("SO-1", SalesOrderStatus.FULFILLING)
        saveFulfillment("F1", "SO-1", FulfillmentStatus.CANCELLED)
        saveFulfillment("F2", "SO-1", FulfillmentStatus.SHIPPED)
        `when`(fulfillmentOrderService.findBySalesOrderCode("SO-1"))
            .thenReturn(fulfillmentOrderRepository.listBySalesOrderCode("SO-1"))

        service.refreshStatus("SO-1")

        assertThat(salesOrderRepository.findByCode("SO-1")!!.status).isEqualTo(SalesOrderStatus.SHIPPED)
        verify(eventPublisher, times(1)).publish(anyEvent())

        // 再次刷新（已是 SHIPPED）不重复发布
        service.refreshStatus("SO-1")
        verify(eventPublisher, times(1)).publish(anyEvent())
    }

    @Test
    fun `all SHIPPED still transitions SO into SHIPPED and fires receivable once`() {
        saveSalesOrder("SO-2", SalesOrderStatus.FULFILLING)
        saveFulfillment("F3", "SO-2", FulfillmentStatus.SHIPPED)
        `when`(fulfillmentOrderService.findBySalesOrderCode("SO-2"))
            .thenReturn(fulfillmentOrderRepository.listBySalesOrderCode("SO-2"))

        service.refreshStatus("SO-2")

        assertThat(salesOrderRepository.findByCode("SO-2")!!.status).isEqualTo(SalesOrderStatus.SHIPPED)
        verify(eventPublisher, times(1)).publish(anyEvent())
    }

    @Test
    fun `SHIPPED plus active fulfillment keeps SO in FULFILLING without receivable`() {
        saveSalesOrder("SO-3", SalesOrderStatus.FULFILLING)
        saveFulfillment("F4", "SO-3", FulfillmentStatus.SHIPPED)
        saveFulfillment("F5", "SO-3", FulfillmentStatus.PICKING)
        `when`(fulfillmentOrderService.findBySalesOrderCode("SO-3"))
            .thenReturn(fulfillmentOrderRepository.listBySalesOrderCode("SO-3"))

        service.refreshStatus("SO-3")

        assertThat(salesOrderRepository.findByCode("SO-3")!!.status).isEqualTo(SalesOrderStatus.FULFILLING)
        verify(eventPublisher, times(0)).publish(anyEvent())
    }

    @Test
    fun `cancel is rejected with dedicated code when SO has a SHIPPED fulfillment`() {
        saveSalesOrder("SO-4", SalesOrderStatus.FULFILLING)
        saveFulfillment("F6", "SO-4", FulfillmentStatus.SHIPPED)
        saveFulfillment("F7", "SO-4", FulfillmentStatus.PICKING)
        `when`(fulfillmentOrderService.findBySalesOrderCode("SO-4"))
            .thenReturn(fulfillmentOrderRepository.listBySalesOrderCode("SO-4"))

        val ex = assertThrows(BusinessException::class.java) { service.cancel("SO-4") }

        assertThat(ex.code).isEqualTo(BusinessException.SALES_ORDER_HAS_SHIPPED_FULFILLMENT)
        assertThat(salesOrderRepository.findByCode("SO-4")!!.status).isEqualTo(SalesOrderStatus.FULFILLING)
        verify(fulfillmentOrderService, times(0)).cancel("F7")
    }

    @Test
    fun `goods upstream business error on create propagates its real code instead of misreporting GOODS_NOT_FOUND`() {
        // 上游 goods 返回 code=1019（GOODS_UNAVAILABLE）——修复前 data=null 被空 map 兜底吞掉，
        // 所有平台 SKU 被判定「不存在或未在售」而误报 GOODS_NOT_FOUND(1001)
        `when`(goodsFeignClient.listGoodsByShop("WAVESSHOP", cc.miaooo.waves.common.enum.SalesStatus.ON_SALE)).thenReturn(
            cc.miaooo.waves.common.dto.ResponseDto.error(1019, "goods 服务暂不可用")
        )

        val ex = assertThrows(BusinessException::class.java) {
            service.create(
                cc.miaooo.waves.order.dto.CreateSalesOrderRequest(
                    salesOrderCode = "SO-ERR",
                    shopCode = "wavesshop",
                    items = listOf(
                        cc.miaooo.waves.order.dto.SalesOrderItemRequest(
                            platformSku = "PSKU-1", quantity = 1, unitPrice = BigDecimal.TEN
                        )
                    )
                )
            )
        }

        assertThat(ex.code).isEqualTo(1019)
        assertThat(ex.message).isEqualTo("goods 服务暂不可用")
        assertThat(salesOrderRepository.findByCode("SO-ERR")).isNull()
    }

    @Test
    fun `stats counts sales orders by status and list supports multi-status and shopCode filtering`() {
        `when`(goodsFeignClient.listGoodsByShop("WAVESSHOP", cc.miaooo.waves.common.enum.SalesStatus.ON_SALE)).thenReturn(
            cc.miaooo.waves.common.dto.ResponseDto.success(
                listOf(
                    cc.miaooo.waves.goods.client.dto.GoodsClientResponse(
                        shopCode = "WAVESSHOP",
                        platformSku = "PSKU-1",
                        salesPlatform = "INDEPENDENT",
                        salesStatus = cc.miaooo.waves.common.enum.SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    )
                )
            )
        )
        `when`(goodsFeignClient.listGoodsByShop("AMZ-US-1", cc.miaooo.waves.common.enum.SalesStatus.ON_SALE)).thenReturn(
            cc.miaooo.waves.common.dto.ResponseDto.success(
                listOf(
                    cc.miaooo.waves.goods.client.dto.GoodsClientResponse(
                        shopCode = "AMZ-US-1",
                        platformSku = "PSKU-1",
                        salesPlatform = "AMAZON",
                        salesStatus = cc.miaooo.waves.common.enum.SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    )
                )
            )
        )
        val item = cc.miaooo.waves.order.dto.SalesOrderItemRequest(
            platformSku = "PSKU-1",
            quantity = 1,
            unitPrice = BigDecimal.TEN,
        )
        service.create(cc.miaooo.waves.order.dto.CreateSalesOrderRequest(salesOrderCode = "SO-S1", shopCode = "WAVESSHOP", items = listOf(item)))
        service.create(cc.miaooo.waves.order.dto.CreateSalesOrderRequest(salesOrderCode = "SO-S2", shopCode = "amz-us-1", salesPlatform = cc.miaooo.waves.common.enum.SalesPlatform.AMAZON, items = listOf(item)))
        salesOrderRepository.findByCode("SO-S2")!!.status = SalesOrderStatus.CONFIRMED
        service.create(cc.miaooo.waves.order.dto.CreateSalesOrderRequest(salesOrderCode = "SO-S3", shopCode = "WAVESSHOP", items = listOf(item)))
        service.cancel("SO-S3")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus[SalesOrderStatus.PENDING.name]).isEqualTo(1)
        assertThat(stats.byStatus[SalesOrderStatus.CONFIRMED.name]).isEqualTo(1)
        assertThat(stats.byStatus[SalesOrderStatus.CANCELLED.name]).isEqualTo(1)
        assertThat(stats.byStatus[SalesOrderStatus.FULFILLING.name]).isEqualTo(0)

        val multi = service.list(
            org.springframework.data.domain.PageRequest.of(0, 10),
            listOf(SalesOrderStatus.PENDING, SalesOrderStatus.CANCELLED),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.salesOrderCode })
            .containsExactlyInAnyOrder("SO-S1", "SO-S3")

        val byShop = service.list(
            org.springframework.data.domain.PageRequest.of(0, 10),
            statuses = null,
            shopCode = "amz-us-1",
        )
        assertThat(byShop.total).isEqualTo(1)
        assertThat(byShop.content.single().shopCode).isEqualTo("AMZ-US-1")

        val empty = service.list(org.springframework.data.domain.PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(0)
    }

    @Test
    fun `create rejects goods whose shopCode or salesPlatform mismatches the order`() {
        `when`(goodsFeignClient.listGoodsByShop("AMZ-US-1", cc.miaooo.waves.common.enum.SalesStatus.ON_SALE)).thenReturn(
            cc.miaooo.waves.common.dto.ResponseDto.success(
                listOf(
                    cc.miaooo.waves.goods.client.dto.GoodsClientResponse(
                        shopCode = "AMZ-US-1",
                        platformSku = "AMZ-SKU-1",
                        salesPlatform = "AMAZON",
                        salesStatus = cc.miaooo.waves.common.enum.SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    ),
                    cc.miaooo.waves.goods.client.dto.GoodsClientResponse(
                        shopCode = "OTHER-SHOP",
                        platformSku = "WRONG-SHOP-SKU",
                        salesPlatform = "AMAZON",
                        salesStatus = cc.miaooo.waves.common.enum.SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    ),
                )
            )
        )
        val item = cc.miaooo.waves.order.dto.SalesOrderItemRequest(
            platformSku = "AMZ-SKU-1",
            quantity = 1,
            unitPrice = BigDecimal.TEN,
        )

        val exShop = assertThrows(BusinessException::class.java) {
            service.create(
                cc.miaooo.waves.order.dto.CreateSalesOrderRequest(
                    salesOrderCode = "SO-SHOP-MISMATCH",
                    shopCode = "AMZ-US-1",
                    salesPlatform = cc.miaooo.waves.common.enum.SalesPlatform.AMAZON,
                    items = listOf(
                        cc.miaooo.waves.order.dto.SalesOrderItemRequest(
                            platformSku = "WRONG-SHOP-SKU",
                            quantity = 1,
                            unitPrice = BigDecimal.TEN,
                        )
                    ),
                )
            )
        }
        assertThat(exShop.code).isEqualTo(BusinessException.SALES_ORDER_SHOP_MISMATCH)

        val ex = assertThrows(BusinessException::class.java) {
            service.create(
                cc.miaooo.waves.order.dto.CreateSalesOrderRequest(
                    salesOrderCode = "SO-MISMATCH",
                    shopCode = "AMZ-US-1",
                    salesPlatform = cc.miaooo.waves.common.enum.SalesPlatform.INDEPENDENT,
                    items = listOf(item),
                )
            )
        }

        assertThat(ex.code).isEqualTo(BusinessException.SALES_ORDER_PLATFORM_MISMATCH)
        assertThat(salesOrderRepository.findByCode("SO-MISMATCH")).isNull()

        val created = service.create(
            cc.miaooo.waves.order.dto.CreateSalesOrderRequest(
                salesOrderCode = "SO-AMZ-OK",
                shopCode = "amz-us-1",
                salesPlatform = cc.miaooo.waves.common.enum.SalesPlatform.AMAZON,
                items = listOf(item),
            )
        )
        assertThat(created.salesOrderCode).isEqualTo("SO-AMZ-OK")
        assertThat(created.shopCode).isEqualTo("AMZ-US-1")
        assertThat(created.salesPlatform).isEqualTo(cc.miaooo.waves.common.enum.SalesPlatform.AMAZON)
    }

    private fun anyEvent(): DomainEvent<*, *> =
        org.mockito.ArgumentMatchers.any(SalesOrderReceivableRequested::class.java)
            ?: dummyReceivableEvent()

    private fun dummyReceivableEvent(): DomainEvent<*, *> = SalesOrderReceivableRequested(
        "stub",
        SettlementItemPayload(
            itemCode = "stub",
            direction = cc.miaooo.waves.common.enum.SettlementDirection.RECEIVABLE,
            counterpartyType = cc.miaooo.waves.common.enum.CounterpartyType.CUSTOMER,
            counterpartyCode = "stub",
            sourceType = cc.miaooo.waves.common.enum.SettlementSourceType.SALES_ORDER,
            sourceCode = "stub",
            amount = BigDecimal.ZERO,
        )
    )
}
