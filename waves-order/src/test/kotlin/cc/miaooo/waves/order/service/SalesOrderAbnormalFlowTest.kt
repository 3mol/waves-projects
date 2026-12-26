package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsListingChangedPayload
import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.order.consumer.GoodsListingChangedConsumer
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemRequest
import cc.miaooo.waves.order.repository.InMemorySalesOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.math.BigDecimal

class SalesOrderAbnormalFlowTest {

    private lateinit var repo: InMemorySalesOrderRepository
    private lateinit var goodsClient: GoodsFeignClient
    private lateinit var fulfillmentService: FulfillmentOrderService
    private val publishedEvents = mutableListOf<DomainEvent<*, *>>()
    private val publisher = object : EventPublisher {
        override val isTransactional: Boolean = true
        override fun publish(event: DomainEvent<*, *>) { publishedEvents.add(event) }
    }
    private lateinit var service: SalesOrderService
    private lateinit var consumer: GoodsListingChangedConsumer

    @BeforeEach
    fun setUp() {
        repo = InMemorySalesOrderRepository()
        goodsClient = Mockito.mock(GoodsFeignClient::class.java)
        fulfillmentService = Mockito.mock(FulfillmentOrderService::class.java)
        publishedEvents.clear()
        service = SalesOrderService(repo, goodsClient, fulfillmentService, publisher)
        consumer = GoodsListingChangedConsumer(service)
    }

    private fun goods(shop: String, platformSku: String, productSku: String?, platform: String = "INDEPENDENT") =
        GoodsClientResponse(
            shopCode = shop,
            platformSku = platformSku,
            relatedSkuCode = productSku,
            salesPlatform = platform,
            salesStatus = SalesStatus.ON_SALE,
        )

    @Test
    fun `missing skus create ABNORMAL order emit SalesOrderSkuMissing and unlock progressively via GoodsListingChanged`() {
        Mockito.`when`(goodsClient.listGoodsByShop("MEDUSA", SalesStatus.ON_SALE))
            .thenReturn(ResponseDto.success(listOf(goods("MEDUSA", "PSKU-OK", "SKU-OK"))))

        val created = service.createIfAbsent(
            CreateSalesOrderRequest(
                salesOrderCode = "MEDUSA-ord_1",
                platformOrderNo = "ord_1",
                shopCode = "medusa",
                salesPlatform = SalesPlatform.INDEPENDENT,
                items = listOf(
                    SalesOrderItemRequest("PSKU-OK", 1, BigDecimal("10.00")),
                    SalesOrderItemRequest("PSKU-M1", 1, BigDecimal("20.00")),
                    SalesOrderItemRequest("PSKU-M2", 1, BigDecimal("30.00")),
                ),
            ),
        )

        assertThat(created.status).isEqualTo(SalesOrderStatus.ABNORMAL)
        assertThat(created.abnormalReason).isEqualTo(SalesOrderAbnormalReason.SKU_UNMATCHED)
        assertThat(created.abnormalDetail).contains("PSKU-M1").contains("PSKU-M2")
        assertThat(created.items.find { it.platformSku == "PSKU-OK" }?.productSku).isEqualTo("SKU-OK")
        assertThat(created.items.find { it.platformSku == "PSKU-M1" }?.productSku).isEmpty()

        val evt = publishedEvents.single() as SalesOrderSkuMissing
        assertThat(evt.payload.missingPlatformSkus).containsExactly("PSKU-M1", "PSKU-M2")

        // Cannot confirm ABNORMAL order
        assertThatThrownBy { service.confirm("MEDUSA-ord_1") }
            .isInstanceOf(BusinessException::class.java)

        // Ignored event (DRAFT or blank relatedSkuCode)
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                "PSKU-M1",
                GoodsListingChangedPayload(1L, "MEDUSA", "PSKU-M1", "INDEPENDENT", SalesStatus.DRAFT, "SKU-M1", null, GoodsListingChangeType.CREATED),
            ),
        )
        assertThat(service.getByCode("MEDUSA-ord_1").status).isEqualTo(SalesOrderStatus.ABNORMAL)

        // First missing SKU arrives -> still ABNORMAL with only PSKU-M2 remaining
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                "SKU-M1",
                GoodsListingChangedPayload(1L, "MEDUSA", "PSKU-M1", "INDEPENDENT", SalesStatus.ON_SALE, "SKU-M1", null, GoodsListingChangeType.SKU_LINKED),
            ),
        )
        val mid = service.getByCode("MEDUSA-ord_1")
        assertThat(mid.status).isEqualTo(SalesOrderStatus.ABNORMAL)
        assertThat(mid.items.find { it.platformSku == "PSKU-M1" }?.productSku).isEqualTo("SKU-M1")
        assertThat(mid.abnormalDetail).isEqualTo("未匹配平台SKU: PSKU-M2")

        // Second missing SKU arrives -> auto transitions to PENDING
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                "SKU-M2",
                GoodsListingChangedPayload(2L, "MEDUSA", "PSKU-M2", "INDEPENDENT", SalesStatus.ON_SALE, "SKU-M2", null, GoodsListingChangeType.STATUS_CHANGED),
            ),
        )
        val unlocked = service.getByCode("MEDUSA-ord_1")
        assertThat(unlocked.status).isEqualTo(SalesOrderStatus.PENDING)
        assertThat(unlocked.abnormalReason).isNull()
        assertThat(unlocked.abnormalDetail).isNull()
    }

    @Test
    fun `retryMatch unlocks ABNORMAL order manually and cancel is permitted`() {
        Mockito.`when`(goodsClient.listGoodsByShop("MEDUSA", SalesStatus.ON_SALE))
            .thenReturn(ResponseDto.success(emptyList()))

        service.createIfAbsent(
            CreateSalesOrderRequest(
                salesOrderCode = "MEDUSA-ord_2",
                platformOrderNo = "ord_2",
                shopCode = "MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                items = listOf(SalesOrderItemRequest("PSKU-LATE", 2, BigDecimal("15.00"))),
            ),
        )
        assertThat(service.getByCode("MEDUSA-ord_2").status).isEqualTo(SalesOrderStatus.ABNORMAL)

        // Goods becomes available -> manual retryMatch unlocks
        Mockito.`when`(goodsClient.listGoodsByShop("MEDUSA", SalesStatus.ON_SALE))
            .thenReturn(ResponseDto.success(listOf(goods("MEDUSA", "PSKU-LATE", "SKU-LATE"))))
        val matched = service.retryMatch("MEDUSA-ord_2")
        assertThat(matched.status).isEqualTo(SalesOrderStatus.PENDING)
        assertThat(matched.items.single().productSku).isEqualTo("SKU-LATE")

        // retryMatch on non-ABNORMAL fails
        assertThatThrownBy { service.retryMatch("MEDUSA-ord_2") }
            .isInstanceOf(BusinessException::class.java)

        // Cancel on ABNORMAL succeeds
        Mockito.`when`(goodsClient.listGoodsByShop("MEDUSA", SalesStatus.ON_SALE))
            .thenReturn(ResponseDto.success(emptyList()))
        service.createIfAbsent(
            CreateSalesOrderRequest(
                salesOrderCode = "MEDUSA-ord_3",
                platformOrderNo = "ord_3",
                shopCode = "MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                items = listOf(SalesOrderItemRequest("PSKU-NONE", 1, BigDecimal("10.00"))),
            ),
        )
        Mockito.`when`(fulfillmentService.findBySalesOrderCode("MEDUSA-ord_3")).thenReturn(emptyList())
        assertThat(service.cancel("MEDUSA-ord_3").status).isEqualTo(SalesOrderStatus.CANCELLED)
    }
}
