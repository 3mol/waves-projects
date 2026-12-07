package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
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

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var loader: PlatformSkuPoolLoader

    @BeforeEach
    fun setUp() {
        loader = PlatformSkuPoolLoader(goodsFeignClient, MockOrderProperties(skuRefreshMs = 0L))
    }

    private fun stubOnSale(vararg entries: Triple<String, String, String>) {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(
                entries.map { (sku, shop, platform) ->
                    GoodsClientResponse(
                        shopCode = shop,
                        platformSku = sku,
                        salesPlatform = platform,
                        salesStatus = SalesStatus.ON_SALE,
                    )
                },
            ),
        )
    }

    @Test
    @DisplayName("listings：skuPool 显式配置非空时映射为 defaultShopCode 下的 ListingEntry，不访问 goods")
    fun shouldReturnConfiguredPoolWithoutFeign() {
        val configured = PlatformSkuPoolLoader(
            goodsFeignClient,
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
        Mockito.verifyNoInteractions(goodsFeignClient)
    }

    @Test
    @DisplayName("listings：从 goods 拉取在售刊登并过滤空白编码与未知平台")
    fun shouldLoadAndFilterListingsFromGoods() {
        stubOnSale(
            Triple("PSKU-1", "amz-us-1", "amazon"),
            Triple("PSKU-2", "wavesshop", "INDEPENDENT"),
            Triple("", "WAVESSHOP", "INDEPENDENT"),
            Triple("PSKU-3", "", "AMAZON"),
            Triple("PSKU-4", "SHOP-4", "UNKNOWN_PLATFORM"),
        )

        val entries = loader.listings()

        assertThat(entries).containsExactly(
            ListingEntry("PSKU-1", "AMZ-US-1", SalesPlatform.AMAZON),
            ListingEntry("PSKU-2", "WAVESSHOP", SalesPlatform.INDEPENDENT),
        )
    }

    @Test
    @DisplayName("listings：goods 不可达且无缓存时返回空列表，不向上抛异常")
    fun shouldReturnEmptyWhenGoodsDownWithoutCache() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods())
            .thenThrow(RuntimeException("connect refused"))

        assertThat(loader.listings()).isEmpty()
    }

    @Test
    @DisplayName("listings：缓存过期后 goods 不可达时保留上一次成功缓存")
    fun shouldKeepLastGoodCacheWhenGoodsDown() {
        stubOnSale(Triple("PSKU-1", "WAVESSHOP", "INDEPENDENT"))
        assertThat(loader.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))

        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenThrow(RuntimeException("connect refused"))
        assertThat(loader.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))
    }

    @Test
    @DisplayName("listings：上游业务失败（code!=200）走异常分支保旧缓存，不误刷空池")
    fun shouldKeepCacheWhenUpstreamBusinessError() {
        stubOnSale(Triple("PSKU-1", "WAVESSHOP", "INDEPENDENT"))
        assertThat(loader.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))

        Mockito.`when`(goodsFeignClient.listOnSaleGoods())
            .thenReturn(ResponseDto.error(500, "goods internal error"))
        assertThat(loader.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))
    }

    @Test
    @DisplayName("listings：缓存有效期内重复调用不重复打 goods")
    fun shouldHitCacheWithinRefreshWindow() {
        stubOnSale(Triple("PSKU-1", "WAVESSHOP", "INDEPENDENT"))
        val cached = PlatformSkuPoolLoader(
            goodsFeignClient,
            MockOrderProperties(skuRefreshMs = 600_000L),
        )

        assertThat(cached.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))
        assertThat(cached.listings()).containsExactly(ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT))
        Mockito.verify(goodsFeignClient, Mockito.times(1)).listOnSaleGoods()
    }
}
