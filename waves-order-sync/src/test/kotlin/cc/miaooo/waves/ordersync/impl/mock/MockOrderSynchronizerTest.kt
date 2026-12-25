package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.ordersync.impl.amazon.AmazonOrderSynchronizer
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.scheduler.SyncSchedulingConfig
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.math.BigDecimal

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
    @DisplayName("pull：平台 SKU 池为空时返回空列表不抛异常")
    fun shouldReturnEmptyWhenSkuPoolEmpty() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(ResponseDto.success(emptyList()))

        val synchronizer = MockOrderSynchronizer(MockOrderProperties(enabled = true, batchSize = 5), factory(), loader)

        assertThat(synchronizer.pull()).isEmpty()
    }

    @Test
    @DisplayName("pull：按 shopCode 分组生成订单且保留非空 shopCode 与对应平台")
    fun shouldGenerateBatchSizedUniqueOrders() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(
                listOf(
                    GoodsClientResponse(
                        shopCode = "AMZ-US-1",
                        platformSku = "PSKU-1",
                        salesPlatform = "AMAZON",
                        salesStatus = SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-1",
                    ),
                    GoodsClientResponse(
                        shopCode = "AMZ-US-2",
                        platformSku = "PSKU-2",
                        salesPlatform = "AMAZON",
                        salesStatus = SalesStatus.ON_SALE,
                        relatedSkuCode = "SKU-2",
                    ),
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
        assertThat(orders.map { it.salesOrderCode }.distinct()).hasSize(4)
        assertThat(orders.map { it.platformOrderNo }.distinct()).hasSize(4)
        assertThat(orders).allSatisfy { order ->
            assertThat(order.salesOrderCode).startsWith("MOCK-")
            assertThat(order.shopCode).isIn("AMZ-US-1", "AMZ-US-2")
            assertThat(order.salesPlatform).isEqualTo(SalesPlatform.AMAZON)
            assertThat(order.items).isNotEmpty()
        }
    }

    @Test
    @DisplayName("pull：batchSize 配置为 0 时兜底生成 1 条")
    fun shouldGenerateAtLeastOneOrderWhenBatchSizeZero() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(
                listOf(
                    GoodsClientResponse(
                        shopCode = "AMZ-US-1",
                        platformSku = "PSKU-1",
                        salesPlatform = "AMAZON",
                        salesStatus = SalesStatus.ON_SALE,
                    ),
                ),
            ),
        )
        val synchronizer = MockOrderSynchronizer(
            MockOrderProperties(enabled = true, batchSize = 0),
            factory(SalesPlatform.AMAZON),
            loader,
        )

        assertThat(synchronizer.pull()).hasSize(1)
    }

    @Test
    @DisplayName("pull：skuPool 显式配置优先于 goods 服务拉取，使用 defaultShopCode")
    fun shouldPreferConfiguredSkuPoolOverFeign() {
        val props = MockOrderProperties(
            enabled = true,
            batchSize = 2,
            skuPool = listOf("PSKU-FIXED"),
            defaultShopCode = "WAVESSHOP",
        )
        val synchronizer = MockOrderSynchronizer(props, factory(SalesPlatform.INDEPENDENT), PlatformSkuPoolLoader(goodsFeignClient, props))

        val orders = synchronizer.pull()

        assertThat(orders).hasSize(2)
        assertThat(orders.all { it.shopCode == "WAVESSHOP" }).isTrue()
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

    @Test
    @DisplayName("enabled：Mock 同步器启用态随运行期配置切换（兼容 Native AOT）")
    fun enabledReflectsRuntimeProperty() {
        val disabledProps = MockOrderProperties(enabled = false)
        val disabledSync = MockOrderSynchronizer(
            disabledProps,
            factory(SalesPlatform.INDEPENDENT),
            PlatformSkuPoolLoader(goodsFeignClient, disabledProps),
        )
        assertThat(disabledSync.enabled).isFalse()

        val enabledProps = MockOrderProperties(enabled = true)
        val enabledSync = MockOrderSynchronizer(
            enabledProps,
            factory(SalesPlatform.INDEPENDENT),
            PlatformSkuPoolLoader(goodsFeignClient, enabledProps),
        )
        assertThat(enabledSync.enabled).isTrue()
    }

    @Test
    @DisplayName("SyncSchedulingConfig：跳过 enabled=false 的同步器，仅注册启用同步器")
    fun schedulingConfigSkipsDisabledSynchronizers() {
        val disabledProps = MockOrderProperties(enabled = false)
        val disabledSync = MockOrderSynchronizer(
            disabledProps,
            factory(SalesPlatform.INDEPENDENT),
            PlatformSkuPoolLoader(goodsFeignClient, disabledProps),
        )
        val enabledProps = MockOrderProperties(enabled = true, intervalMs = 8000L)
        val enabledSync = AmazonOrderSynchronizer(
            enabledProps,
            factory(SalesPlatform.AMAZON),
            PlatformSkuPoolLoader(goodsFeignClient, enabledProps),
        )
        val publisher = Mockito.mock(PlatformOrderPublisher::class.java)
        val registrar = ScheduledTaskRegistrar()

        SyncSchedulingConfig(listOf(disabledSync, enabledSync), publisher, SyncStats()).configureTasks(registrar)

        assertThat(registrar.triggerTaskList).hasSize(1)
    }
}
