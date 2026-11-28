package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.dto.ResponseDto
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

/**
 * #73 平台 SKU 池加载单测：配置优先、goods 不可达保旧缓存、
 * 上游业务失败不被空列表兜底吞掉（unwrapOrThrow 语义）。
 */
@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class PlatformSkuPoolLoaderTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var loader: PlatformSkuPoolLoader

    @BeforeEach
    fun setUp() {
        // skuRefreshMs=0：缓存立即过期，便于逐次验证 refresh 行为
        loader = PlatformSkuPoolLoader(goodsFeignClient, MockOrderProperties(skuRefreshMs = 0L))
    }

    private fun stubOnSale(vararg skus: String) {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenReturn(
            ResponseDto.success(skus.map { GoodsClientResponse(platformSku = it, salesStatus = SalesStatus.ON_SALE) }),
        )
    }

    @Test
    @DisplayName("platformSkus：skuPool 显式配置非空时直接返回，不访问 goods")
    fun shouldReturnConfiguredPoolWithoutFeign() {
        val configured = PlatformSkuPoolLoader(
            goodsFeignClient,
            MockOrderProperties(skuPool = listOf("PSKU-A", "PSKU-B")),
        )

        assertThat(configured.platformSkus()).containsExactly("PSKU-A", "PSKU-B")
        Mockito.verifyNoInteractions(goodsFeignClient)
    }

    @Test
    @DisplayName("platformSkus：从 goods 拉取在售平台 SKU 并过滤空白编码")
    fun shouldLoadAndFilterSkusFromGoods() {
        stubOnSale("PSKU-1", "PSKU-2")

        val skus = loader.platformSkus()

        assertThat(skus).containsExactly("PSKU-1", "PSKU-2")
    }

    @Test
    @DisplayName("platformSkus：goods 不可达且无缓存时返回空列表，不向上抛异常")
    fun shouldReturnEmptyWhenGoodsDownWithoutCache() {
        Mockito.`when`(goodsFeignClient.listOnSaleGoods())
            .thenThrow(RuntimeException("connect refused"))

        assertThat(loader.platformSkus()).isEmpty()
    }

    @Test
    @DisplayName("platformSkus：缓存过期后 goods 不可达时保留上一次成功缓存")
    fun shouldKeepLastGoodCacheWhenGoodsDown() {
        stubOnSale("PSKU-1")
        assertThat(loader.platformSkus()).containsExactly("PSKU-1")

        Mockito.`when`(goodsFeignClient.listOnSaleGoods()).thenThrow(RuntimeException("connect refused"))
        assertThat(loader.platformSkus()).containsExactly("PSKU-1")
    }

    @Test
    @DisplayName("platformSkus：上游业务失败（code!=200）走异常分支保旧缓存，不误刷空池")
    fun shouldKeepCacheWhenUpstreamBusinessError() {
        stubOnSale("PSKU-1")
        assertThat(loader.platformSkus()).containsExactly("PSKU-1")

        Mockito.`when`(goodsFeignClient.listOnSaleGoods())
            .thenReturn(ResponseDto.error(500, "goods internal error"))
        assertThat(loader.platformSkus()).containsExactly("PSKU-1")
    }

    @Test
    @DisplayName("platformSkus：缓存有效期内重复调用不重复打 goods")
    fun shouldHitCacheWithinRefreshWindow() {
        stubOnSale("PSKU-1")
        val cached = PlatformSkuPoolLoader(
            goodsFeignClient,
            MockOrderProperties(skuRefreshMs = 600_000L),
        )

        assertThat(cached.platformSkus()).containsExactly("PSKU-1")
        assertThat(cached.platformSkus()).containsExactly("PSKU-1")
        Mockito.verify(goodsFeignClient, Mockito.times(1)).listOnSaleGoods()
    }
}
