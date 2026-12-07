package cc.miaooo.waves.order.consumer

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemRequest
import cc.miaooo.waves.order.service.SalesOrderService
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 纯单测（不启 Spring / Kafka）：验证消费端不再吞异常——
 * 瞬时与确定性失败都上抛给 DefaultErrorHandler（重试 3 次后进 DLT）。
 *
 * 桩与校验都用与消费端构造完全一致的 data class 实例（等值匹配），不使用 Mockito matcher。
 */
class PlatformOrderConsumerTest {

    private val salesOrderService: SalesOrderService = mock(SalesOrderService::class.java)
    private val consumer = PlatformOrderConsumer(salesOrderService)

    private fun event(salesOrderCode: String = "SO-1") = PlatformOrderReceived(
        aggregateId = "PO-EXT-1",
        payload = PlatformOrderPayload(
            salesOrderCode = salesOrderCode,
            platformOrderNo = "PO-EXT-1",
            salesPlatform = SalesPlatform.AMAZON,
            items = listOf(PlatformOrderItemPayload("PSKU-1", 2, BigDecimal.TEN)),
            placedAt = LocalDateTime.now(),
            shopCode = "AMZ-US-1",
        ),
    )

    /** 与消费端 onPlatformOrder 中构造的请求完全一致（data class 等值）。 */
    private fun expectedRequest(salesOrderCode: String = "SO-1") = CreateSalesOrderRequest(
        salesOrderCode = salesOrderCode,
        platformOrderNo = "PO-EXT-1",
        shopCode = "AMZ-US-1",
        salesPlatform = SalesPlatform.AMAZON,
        items = listOf(SalesOrderItemRequest("PSKU-1", 2, BigDecimal.TEN)),
    )

    @Test
    fun `maps payload to create request and delegates to createIfAbsent`() {
        consumer.onPlatformOrder(event())

        verify(salesOrderService).createIfAbsent(expectedRequest())
    }

    @Test
    fun `transient goods outage (GOODS_UNAVAILABLE) propagates for retry and DLT`() {
        doThrow(BusinessException(BusinessException.GOODS_UNAVAILABLE, "调用 goods 服务校验平台SKU失败"))
            .`when`(salesOrderService).createIfAbsent(expectedRequest())

        assertThatThrownBy { consumer.onPlatformOrder(event()) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code")
            .isEqualTo(BusinessException.GOODS_UNAVAILABLE)
    }

    @Test
    fun `deterministic business failure also propagates for DLT`() {
        doThrow(BusinessException(BusinessException.GOODS_NOT_FOUND, "平台SKU不存在或未在售"))
            .`when`(salesOrderService).createIfAbsent(expectedRequest())

        assertThatCode { consumer.onPlatformOrder(event()) }
            .isInstanceOf(BusinessException::class.java)
    }
}
