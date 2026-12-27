package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.ListingEntry
import cc.miaooo.waves.ordersync.spi.LocalGoodsListingReader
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

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class MockOrderSynchronizerTest {

    @Mock private lateinit var listingReader: LocalGoodsListingReader

    private lateinit var loader: PlatformSkuPoolLoader

    @BeforeEach
    fun setUp() {
        loader = PlatformSkuPoolLoader(listingReader, MockOrderProperties())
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
        Mockito.`when`(listingReader.listOnSaleListings()).thenReturn(emptyList())
        val synchronizer = MockOrderSynchronizer(MockOrderProperties(enabled = true, batchSize = 5), factory(), loader)
        assertThat(synchronizer.pull()).isEmpty()
    }

    @Test
    @DisplayName("pull：按 shopCode 分组生成订单且保留非空 shopCode 与对应平台")
    fun shouldGenerateBatchSizedUniqueOrders() {
        Mockito.`when`(listingReader.listOnSaleListings()).thenReturn(
            listOf(
                ListingEntry("PSKU-1", "AMZ-US-1", SalesPlatform.AMAZON),
                ListingEntry("PSKU-2", "AMZ-US-2", SalesPlatform.AMAZON),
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
        assertThat(orders).allSatisfy { order ->
            assertThat(order.salesOrderCode).startsWith("MOCK-")
            assertThat(order.shopCode).isIn("AMZ-US-1", "AMZ-US-2")
            assertThat(order.salesPlatform).isEqualTo(SalesPlatform.AMAZON)
            assertThat(order.items).isNotEmpty()
        }
    }

    @Test
    @DisplayName("pull：batchSize 配置为 0 时兜底生成 1 条，paused 状态返回空列表")
    fun shouldHandleBatchSizeZeroAndPausedState() {
        Mockito.`when`(listingReader.listOnSaleListings()).thenReturn(
            listOf(ListingEntry("PSKU-1", "AMZ-US-1", SalesPlatform.AMAZON)),
        )
        val props = MockOrderProperties(enabled = true, autoStart = false, batchSize = 0)
        val state = MockSyncState(props)
        val synchronizer = MockOrderSynchronizer(props, factory(SalesPlatform.AMAZON), loader, state)

        assertThat(synchronizer.pull()).isEmpty()
        state.start()
        assertThat(synchronizer.pull()).hasSize(1)
        state.pause()
        assertThat(synchronizer.pull()).isEmpty()
    }

    @Test
    @DisplayName("pull：skuPool 显式配置优先于本地镜像读取")
    fun shouldPreferConfiguredSkuPool() {
        val props = MockOrderProperties(
            enabled = true,
            batchSize = 2,
            skuPool = listOf("PSKU-FIXED"),
            defaultShopCode = "WAVESSHOP",
        )
        val synchronizer = MockOrderSynchronizer(props, factory(SalesPlatform.INDEPENDENT), PlatformSkuPoolLoader(listingReader, props))

        val orders = synchronizer.pull()
        assertThat(orders).hasSize(2)
        assertThat(orders.all { it.shopCode == "WAVESSHOP" }).isTrue()
        Mockito.verifyNoInteractions(listingReader)
    }

    @Test
    @DisplayName("platform/interval/enabled：反映运行期属性配置")
    fun shouldReportRuntimeProperties() {
        val disabledProps = MockOrderProperties(enabled = false, intervalMs = 2500L, initialDelayMs = 100L)
        val disabledSync = MockOrderSynchronizer(
            disabledProps,
            factory(SalesPlatform.INDEPENDENT),
            PlatformSkuPoolLoader(listingReader, disabledProps),
        )
        assertThat(disabledSync.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(disabledSync.intervalMs).isEqualTo(2500L)
        assertThat(disabledSync.initialDelayMs).isEqualTo(100L)
        assertThat(disabledSync.enabled).isFalse()

        disabledProps.enabled = true
        assertThat(disabledSync.enabled).isTrue()
    }
}
