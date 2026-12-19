package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.base.client.BaseShopFeignClient
import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class ActiveShopProviderTest {

    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = current
        fun advanceMillis(ms: Long) {
            current = current.plusMillis(ms)
        }
    }

    @Test
    fun `disabled validation returns null and NoOp returns null`() {
        assertNull(NoOpActiveShopProvider.getActiveShopCodes())
        val feign = Mockito.mock(BaseShopFeignClient::class.java)
        val provider = FeignActiveShopProvider(feign, ChannelInventoryProperties(), false)
        assertNull(provider.getActiveShopCodes())
        Mockito.verifyNoInteractions(feign)
    }

    @Test
    fun `caches active shop codes within TTL, refreshes after TTL, and falls back to stale cache on error`() {
        val feign = Mockito.mock(BaseShopFeignClient::class.java)
        val clock = MutableClock(Instant.parse("2026-12-07T10:00:00Z"))
        val provider = FeignActiveShopProvider(
            baseShopFeignClient = feign,
            properties = ChannelInventoryProperties(activeShopCacheTtlMs = 30000L),
            validationEnabled = true,
            clock = clock,
        )

        Mockito.`when`(feign.listActiveShops()).thenReturn(
            ResponseDto.success(
                listOf(
                    ShopClientResponse(id = 1L, shopCode = "shop-a", shopName = "A", salesPlatform = SalesPlatform.AMAZON, status = 1),
                    ShopClientResponse(id = 2L, shopCode = "WAVESSHOP", shopName = "W", salesPlatform = SalesPlatform.INDEPENDENT, status = 1),
                ),
            ),
        )

        // 1st call fetches
        assertEquals(setOf("SHOP-A", "WAVESSHOP"), provider.getActiveShopCodes())
        // Within 30s TTL hits cache
        clock.advanceMillis(20_000L)
        assertEquals(setOf("SHOP-A", "WAVESSHOP"), provider.getActiveShopCodes())
        Mockito.verify(feign, Mockito.times(1)).listActiveShops()

        // After TTL expires, refreshes from Feign
        clock.advanceMillis(15_000L)
        Mockito.`when`(feign.listActiveShops()).thenReturn(
            ResponseDto.success(
                listOf(ShopClientResponse(id = 1L, shopCode = "SHOP-A", shopName = "A", salesPlatform = SalesPlatform.AMAZON, status = 1)),
            ),
        )
        assertEquals(setOf("SHOP-A"), provider.getActiveShopCodes())
        Mockito.verify(feign, Mockito.times(2)).listActiveShops()

        // If Feign throws after next expiry, falls back cleanly to stale cache
        clock.advanceMillis(40_000L)
        Mockito.`when`(feign.listActiveShops()).thenThrow(RuntimeException("base unavailable"))
        assertEquals(setOf("SHOP-A"), provider.getActiveShopCodes())
    }

    @Test
    fun `cold cache propagates error when base service fails`() {
        val feign = Mockito.mock(BaseShopFeignClient::class.java)
        Mockito.`when`(feign.listActiveShops()).thenThrow(RuntimeException("connection refused"))
        val provider = FeignActiveShopProvider(feign, ChannelInventoryProperties(), true)
        assertThrows(RuntimeException::class.java) {
            provider.getActiveShopCodes()
        }
    }

    @Test
    fun `invalidate forces immediate refresh within TTL and falls back to previous cache on error`() {
        val feign = Mockito.mock(BaseShopFeignClient::class.java)
        val clock = MutableClock(Instant.parse("2026-12-07T10:00:00Z"))
        val provider = FeignActiveShopProvider(
            baseShopFeignClient = feign,
            properties = ChannelInventoryProperties(activeShopCacheTtlMs = 30000L),
            validationEnabled = true,
            clock = clock,
        )

        Mockito.`when`(feign.listActiveShops()).thenReturn(
            ResponseDto.success(
                listOf(ShopClientResponse(id = 1L, shopCode = "SHOP-A", shopName = "A", salesPlatform = SalesPlatform.AMAZON, status = 1)),
            ),
        )
        assertEquals(setOf("SHOP-A"), provider.getActiveShopCodes())

        // Newly created shop within 30s TTL must become visible immediately after invalidate()
        clock.advanceMillis(2_000L)
        Mockito.`when`(feign.listActiveShops()).thenReturn(
            ResponseDto.success(
                listOf(
                    ShopClientResponse(id = 1L, shopCode = "SHOP-A", shopName = "A", salesPlatform = SalesPlatform.AMAZON, status = 1),
                    ShopClientResponse(id = 2L, shopCode = "SHOP-B", shopName = "B", salesPlatform = SalesPlatform.AMAZON, status = 1),
                ),
            ),
        )
        provider.invalidate()
        assertEquals(setOf("SHOP-A", "SHOP-B"), provider.getActiveShopCodes())
        Mockito.verify(feign, Mockito.times(2)).listActiveShops()

        // If refresh after invalidate fails, still preserves last known active shops
        clock.advanceMillis(1_000L)
        Mockito.`when`(feign.listActiveShops()).thenThrow(RuntimeException("transient error"))
        provider.invalidate()
        assertEquals(setOf("SHOP-A", "SHOP-B"), provider.getActiveShopCodes())
        Mockito.verify(feign, Mockito.times(3)).listActiveShops()
    }
}
