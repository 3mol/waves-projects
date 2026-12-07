package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.repository.InMemoryShopRepository
import cc.miaooo.waves.common.enum.SalesPlatform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class BuiltinShopSeederTest {

    @Test
    fun seedsDefaultWavesShopIdempotently() {
        val repo = InMemoryShopRepository()
        val seeder = BuiltinShopSeeder(repo)

        seeder.run(null)
        seeder.seedAll()

        assertEquals(1, repo.findAll().size)
        val shop = repo.findByShopCode("WAVESSHOP")
        assertNotNull(shop)
        assertEquals("WAVESSHOP", shop!!.shopCode)
        assertEquals("WavesShop", shop.shopName)
        assertEquals(SalesPlatform.INDEPENDENT, shop.salesPlatform)
        assertEquals(1, shop.status)
    }
}
