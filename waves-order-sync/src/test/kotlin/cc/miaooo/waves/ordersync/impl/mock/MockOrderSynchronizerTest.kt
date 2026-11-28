package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.impl.amazon.AmazonOrderSynchronizer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

/**
 * #73 同步器单测：Mock/Amazon 同步器的 SKU 池边界（空池返回空不抛异常）、
 * 批量条数下限保护（batchSize coerceAtLeast 1）与平台标识。
 */
@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class MockOrderSynchronizerTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var loader: PlatformSkuPoolLoader

    @BeforeEach
    fun setUp() {
        loader = PlatformSkuPoolLoader(goodsFeignClient, MockOrderProperties())
    }

    private fun factory(vararg platforms: SalesPlatform) = MockOrderFactory(
        MockOrderProperties(
            enabled = true,
            platforms = platforms.toList(),
            priceMin = BigDecimal.TEN,
            priceMax = BigDecimal(100),
        ),
    ).apply { random = kotlin.random.Random(42L) }

    @Test
    @DisplayName("pull：平台 SKU 池为空时返回空列表不抛异常（等 goods 就绪后自动恢复）")
    fun shouldReturnEmptyWhenSkuPoolEmpty() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(ResponseDto.success(emptyList()))

        val synchronizer = MockOrderSynchronizer(MockOrderProperties(enabled = true, batchSize = 5), factory(), loader)

        assertThat(synchronizer.pull()).isEmpty()
    }

    @Test
    @DisplayName("pull：SKU 池就绪时按 batchSize 生成订单，且每条编码唯一（天然幂等键）")
    fun shouldGenerateBatchSizedUniqueOrders() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(
                listOf(
                    GoodsClientResponse(platformSku = "PSKU-1", salesStatus = SalesStatus.ON_SALE, relatedSkuCode = "SKU-1"),
                    GoodsClientResponse(platformSku = "PSKU-2", salesStatus = SalesStatus.ON_SALE, relatedSkuCode = "SKU-2"),
                ),
            ),
        )
        val synchronizer = MockOrderSynchronizer(
            MockOrderProperties(enabled = true, batchSize = 4),
            factory(SalesPlatform.AMAZON),
            loader,
        )

        val orders = synchronizer.pull()

        assertThat(orders).hasSize(4)
        // 同批次内 salesOrderCode / platformOrderNo 均唯一——下游按码去重的前提
        assertThat(orders.map { it.salesOrderCode }.distinct()).hasSize(4)
        assertThat(orders.map { it.platformOrderNo }.distinct()).hasSize(4)
        assertThat(orders).allSatisfy { order ->
            assertThat(order.salesOrderCode).startsWith("MOCK-")
            assertThat(order.items).isNotEmpty()
        }
    }

    @Test
    @DisplayName("pull：batchSize 配置为 0 时兜底生成 1 条，避免空转")
    fun shouldGenerateAtLeastOneOrderWhenBatchSizeZero() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(listOf(GoodsClientResponse(platformSku = "PSKU-1", salesStatus = SalesStatus.ON_SALE))),
        )
        val synchronizer = MockOrderSynchronizer(
            MockOrderProperties(enabled = true, batchSize = 0),
            factory(SalesPlatform.AMAZON),
            loader,
        )

        assertThat(synchronizer.pull()).hasSize(1)
    }

    @Test
    @DisplayName("pull：skuPool 显式配置优先于 goods 服务拉取，不触发 Feign 调用")
    fun shouldPreferConfiguredSkuPoolOverFeign() {
        val props = MockOrderProperties(enabled = true, batchSize = 2, skuPool = listOf("PSKU-FIXED"))
        val synchronizer = MockOrderSynchronizer(props, factory(SalesPlatform.AMAZON), PlatformSkuPoolLoader(goodsFeignClient, props))

        val orders = synchronizer.pull()

        assertThat(orders).hasSize(2)
        assertThat(orders.flatMap { order -> order.items.map { it.platformSku } }).containsOnly("PSKU-FIXED")
        Mockito.verifyNoInteractions(goodsFeignClient)
    }

    @Test
    @DisplayName("platform/interval：Mock 同步器以 INDEPENDENT 为逻辑平台，节奏取配置值")
    fun shouldReportIndependentPlatformAndConfiguredInterval() {
        val props = MockOrderProperties(enabled = true, intervalMs = 2500L, initialDelayMs = 100L)
        val synchronizer = MockOrderSynchronizer(props, factory(SalesPlatform.INDEPENDENT), PlatformSkuPoolLoader(goodsFeignClient, props))

        assertThat(synchronizer.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(synchronizer.intervalMs).isEqualTo(2500L)
        assertThat(synchronizer.initialDelayMs).isEqualTo(100L)
    }

    @Test
    @DisplayName("Amazon 同步器：占位实现 pull 恒返回空列表，平台标识与节奏正确")
    fun amazonSynchronizerAlwaysPullsEmpty() {
        val props = MockOrderProperties(intervalMs = 8000L)
        val synchronizer = AmazonOrderSynchronizer(props, factory(SalesPlatform.AMAZON), PlatformSkuPoolLoader(goodsFeignClient, props))

        assertThat(synchronizer.platform).isEqualTo(SalesPlatform.AMAZON)
        assertThat(synchronizer.intervalMs).isEqualTo(8000L)
        assertThat(synchronizer.pull()).isEmpty()
        Mockito.verifyNoInteractions(goodsFeignClient)
    }
}
