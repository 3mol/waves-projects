package cc.miaooo.waves.ordersync.publishing

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * #73 拉单投递器单测：批量投递的单条隔离语义——中间订单投递失败不阻断批次，
 * 调用方拿到「实际成功条数」用于 failed 统计。
 */
@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class PlatformOrderPublisherTest {

    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var publisher: PlatformOrderPublisher

    @BeforeEach
    fun setUp() {
        publisher = PlatformOrderPublisher(eventPublisher)
    }

    private fun order(
        salesOrderCode: String,
        platformOrderNo: String = salesOrderCode,
        shopCode: String = "AMZ-US-1",
    ) = PlatformOrder(
        salesOrderCode = salesOrderCode,
        platformOrderNo = platformOrderNo,
        salesPlatform = SalesPlatform.AMAZON,
        shopCode = shopCode,
        items = listOf(PlatformOrderItem("PSKU-1", 2, BigDecimal("19.99"))),
        placedAt = LocalDateTime.now(),
    )

    @Test
    @DisplayName("publishAll：全部订单投递成功时返回条数且事件字段完整")
    fun shouldPublishAllOrdersAndReturnCount() {
        val published = publisher.publishAll(listOf(order("SO-1"), order("SO-2"), order("SO-3")))

        assertThat(published).isEqualTo(3)
        verify(eventPublisher, times(3)).publish(anyEvent())
    }

    @Test
    @DisplayName("publishAll：事件聚合以 platformOrderNo 为 aggregateId，商品行字段一一映射")
    fun shouldMapPlatformOrderToEventPayload() {
        val captor = org.mockito.ArgumentCaptor.forClass(PlatformOrderReceived::class.java)
        publisher.publishAll(listOf(order("SO-1", platformOrderNo = "AMZ-EXT-1")))

        verify(eventPublisher).publish(captor.capture() ?: dummyEvent())
        val event = captor.value
        assertThat(event.aggregateId).isEqualTo("AMZ-EXT-1")
        assertThat(event.payload.salesOrderCode).isEqualTo("SO-1")
        assertThat(event.payload.salesPlatform).isEqualTo(SalesPlatform.AMAZON)
        assertThat(event.payload.shopCode).isEqualTo("AMZ-US-1")
        assertThat(event.payload.items).hasSize(1)
        assertThat(event.payload.items.single().platformSku).isEqualTo("PSKU-1")
        assertThat(event.payload.items.single().quantity).isEqualTo(2)
        assertThat(event.payload.items.single().unitPrice).isEqualByComparingTo("19.99")
    }

    @Test
    @DisplayName("publishAll：中间订单投递失败不阻断批次，失败条目被跳过且计入差额")
    fun shouldSkipFailedOrderAndContinueRemainder() {
        doThrow(RuntimeException("kafka down"))
            .doAnswer { }
            .doAnswer { }
            .`when`(eventPublisher).publish(anyEvent())

        val published = publisher.publishAll(listOf(order("SO-1"), order("SO-2"), order("SO-3")))

        // 第 1 条失败、第 2/3 条继续投递——批次不中断
        assertThat(published).isEqualTo(2)
        verify(eventPublisher, times(3)).publish(anyEvent())
    }

    @Test
    @DisplayName("publishAll：全部失败时返回 0 且异常不向上传播")
    fun shouldReturnZeroWhenAllPublishesFail() {
        doThrow(RuntimeException("kafka down")).`when`(eventPublisher).publish(anyEvent())

        val published = publisher.publishAll(listOf(order("SO-1"), order("SO-2")))

        assertThat(published).isEqualTo(0)
    }

    @Test
    @DisplayName("publishAll：空批次直接返回 0，不触发任何投递")
    fun shouldReturnZeroForEmptyBatch() {
        val published = publisher.publishAll(emptyList())

        assertThat(published).isEqualTo(0)
        verify(eventPublisher, times(0)).publish(anyEvent())
    }

    private fun anyEvent(): PlatformOrderReceived =
        org.mockito.ArgumentMatchers.any(PlatformOrderReceived::class.java) ?: dummyEvent()

    private fun dummyEvent() = PlatformOrderReceived(
        aggregateId = "stub",
        payload = cc.miaooo.waves.common.event.PlatformOrderPayload(
            salesOrderCode = "stub",
            platformOrderNo = "stub",
            salesPlatform = SalesPlatform.AMAZON,
            items = emptyList(),
            placedAt = LocalDateTime.now(),
        ),
    )
}
