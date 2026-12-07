package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemRequest
import cc.miaooo.waves.order.repository.InMemorySalesOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.Collections

/**
 * #23 验收：并发单测——同码并发创建只成功一张；createIfAbsent 并发只建一单；
 * in-memory 更新后 updatedAt 前进（与 db 的 @PreUpdate 同语义）。
 */
@ExtendWith(MockitoExtension::class)
class SalesOrderConcurrencyTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient
    @Mock private lateinit var fulfillmentOrderService: FulfillmentOrderService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var repository: InMemorySalesOrderRepository
    private lateinit var service: SalesOrderService

    @BeforeEach
    fun setUp() {
        repository = InMemorySalesOrderRepository()
        service = SalesOrderService(repository, goodsFeignClient, fulfillmentOrderService, eventPublisher)
        `when`(goodsFeignClient.listGoodsByShop("WAVESSHOP", SalesStatus.ON_SALE)).thenReturn(
            cc.miaooo.waves.common.dto.ResponseDto.success(
                listOf(
                    GoodsClientResponse(
                        shopCode = "WAVESSHOP",
                        platformSku = "PSKU-1",
                        salesPlatform = "INDEPENDENT",
                        salesStatus = SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    ),
                ),
            ),
        )
    }

    private fun request(code: String) = CreateSalesOrderRequest(
        salesOrderCode = code,
        platformOrderNo = "PO-1",
        shopCode = "WAVESSHOP",
        items = listOf(SalesOrderItemRequest("PSKU-1", 1, BigDecimal("10.00"))),
    )

    @Test
    fun `two concurrent creates with the same code yield exactly one order`() {
        val outcomes = runConcurrently(
            listOf(
                { service.create(request("SO-DUP")) },
                { service.create(request("SO-DUP")) },
            )
        )

        val successes = outcomes.count { it == null }
        val duplicateErrors = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.SALES_ORDER_CODE_DUPLICATE }

        assertThat(successes).isEqualTo(1)
        assertThat(duplicateErrors).hasSize(1)
        // 修复前：existsByCode 检查与 save 非原子，两线程可双双通过 → 两张同码订单
        assertThat(repository.findAll()).hasSize(1)
        assertThat(repository.findAll().map { it.salesOrderCode }).containsExactly("SO-DUP")
    }

    @Test
    fun `two concurrent createIfAbsent with the same code create exactly one order and both return it`() {
        val responses = Collections.synchronizedList(mutableListOf<Long?>())

        val outcomes = runConcurrently(
            listOf(
                {
                    val r = service.createIfAbsent(request("SO-IDEM"))
                    responses.add(r.id)
                },
                {
                    val r = service.createIfAbsent(request("SO-IDEM"))
                    responses.add(r.id)
                },
            )
        )

        // Kafka rebalance 重复消费场景：两方都必须成功（幂等），且指向同一张订单
        assertThat(outcomes).allMatch { it == null }
        assertThat(repository.findAll()).hasSize(1)
        assertThat(responses).hasSize(2)
        assertThat(responses[0]).isNotNull
        assertThat(responses[0]).isEqualTo(responses[1])
    }

    @Test
    fun `in-memory update advances updatedAt via the shared BaseEntity callback`() {
        val order = service.create(request("SO-TS")).let { repository.findByCode("SO-TS")!! }
        val createdAt = order.createdAt

        // 人为拨回旧值，排除时钟粒度影响后断言「必然前进」
        order.updatedAt = LocalDateTime.now().minusHours(1)
        order.status = cc.miaooo.waves.common.enum.SalesOrderStatus.CONFIRMED

        repository.save(order)

        val reloaded = repository.findByCode("SO-TS")!!
        assertThat(reloaded.updatedAt).isAfter(LocalDateTime.now().minusHours(1))
        assertThat(reloaded.updatedAt).isAfterOrEqualTo(createdAt)
    }
}
