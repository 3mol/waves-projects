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

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class PlatformSkuPoolLoaderTest {

    @Mock private lateinit var listingReader: LocalGoodsListingReader

    private lateinit var loader: PlatformSkuPoolLoader

    @BeforeEach
    fun setUp() {
        loader = PlatformSkuPoolLoader(listingReader, MockOrderProperties())
    }

    @Test
    @DisplayName("listings：skuPool 显式配置非空时映射为 defaultShopCode 下的 ListingEntry，不访问镜像表")
    fun shouldReturnConfiguredPoolWithoutReader() {
        val configured = PlatformSkuPoolLoader(
            listingReader,
            MockOrderProperties(
                skuPool = listOf("PSKU-A", " ", "PSKU-B"),
                defaultShopCode = "amz-us-1",
                platforms = listOf(SalesPlatform.AMAZON),
            ),
        )

        assertThat(configured.listings()).containsExactly(
            ListingEntry("PSKU-A", "AMZ-US-1", SalesPlatform.AMAZON),
            ListingEntry("PSKU-B", "AMZ-US-1", SalesPlatform.AMAZON),
        )
        Mockito.verifyNoInteractions(listingReader)
    }

    @Test
    @DisplayName("listings：从本地刊登镜像读取并过滤空白编码")
    fun shouldLoadAndFilterListingsFromLocalReader() {
        Mockito.`when`(listingReader.listOnSaleListings()).thenReturn(
            listOf(
                ListingEntry("PSKU-1", "amz-us-1", SalesPlatform.AMAZON),
                ListingEntry("PSKU-2", "wavesshop", SalesPlatform.INDEPENDENT),
                ListingEntry("", "WAVESSHOP", SalesPlatform.INDEPENDENT),
                ListingEntry("PSKU-3", " ", SalesPlatform.AMAZON),
            ),
        )

        assertThat(loader.listings()).containsExactly(
            ListingEntry("PSKU-1", "AMZ-US-1", SalesPlatform.AMAZON),
            ListingEntry("PSKU-2", "WAVESSHOP", SalesPlatform.INDEPENDENT),
        )
    }

    @Test
    @DisplayName("listings：读取异常时降级返回空列表不抛错")
    fun shouldReturnEmptyWhenReaderFails() {
        Mockito.`when`(listingReader.listOnSaleListings())
            .thenThrow(RuntimeException("db unavailable"))

        assertThat(loader.listings()).isEmpty()
    }
}
