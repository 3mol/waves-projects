package cc.miaooo.waves.ordersync.listing

import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsListingChangedPayload
import cc.miaooo.waves.ordersync.listing.entity.LocalGoodsListing
import cc.miaooo.waves.ordersync.listing.repository.InMemoryLocalGoodsListingRepository
import cc.miaooo.waves.ordersync.listing.repository.jpa.JpaLocalGoodsListingRepositoryAdapter
import cc.miaooo.waves.ordersync.listing.repository.jpa.JpaLocalGoodsListingRepositoryInner
import cc.miaooo.waves.ordersync.spi.ListingEntry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.util.Optional

class LocalGoodsListingTest {

    private fun event(
        shopCode: String,
        platformSku: String,
        salesPlatform: String,
        salesStatus: SalesStatus,
        relatedSkuCode: String? = "SKU-1",
    ) = GoodsListingChanged(
        aggregateId = relatedSkuCode ?: platformSku,
        payload = GoodsListingChangedPayload(
            goodsId = 1L,
            shopCode = shopCode,
            platformSku = platformSku,
            salesPlatform = salesPlatform,
            salesStatus = salesStatus,
            relatedSkuCode = relatedSkuCode,
            changeType = GoodsListingChangeType.CREATED,
        ),
    )

    @Test
    fun `consumer upserts listings and reader exposes only ON_SALE entries`() {
        val repo = InMemoryLocalGoodsListingRepository()
        val service = LocalGoodsListingService(repo)
        val consumer = GoodsListingChangedConsumer(service)

        consumer.onGoodsListingChanged(event("wavesshop", "PSKU-1", "independent", SalesStatus.ON_SALE))
        consumer.onGoodsListingChanged(event("AMZ-US", "PSKU-2", "AMAZON", SalesStatus.DRAFT))
        consumer.onGoodsListingChanged(event(" ", "PSKU-BAD", "AMAZON", SalesStatus.ON_SALE))
        consumer.onGoodsListingChanged(event("AMZ-US", "PSKU-BAD-P", "UNKNOWN", SalesStatus.ON_SALE))

        assertThat(service.listOnSaleListings()).containsExactly(
            ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT),
        )

        // Update existing listing from ON_SALE -> OFF_SALE
        consumer.onGoodsListingChanged(event("WAVESSHOP", "PSKU-1", "INDEPENDENT", SalesStatus.OFF_SALE, relatedSkuCode = " "))
        assertThat(service.listOnSaleListings()).isEmpty()
        assertThat(repo.findByShopCodeAndPlatformSku("WAVESSHOP", "PSKU-1")?.relatedSkuCode).isNull()

        // Verify in-memory repository CRUD methods
        val saved = repo.findByShopCodeAndPlatformSku("WAVESSHOP", "PSKU-1")!!
        assertThat(repo.findById(saved.id!!)).isNotNull
        assertThat(repo.findAll(PageRequest.of(0, 10)).content).hasSize(2)
        assertThat(repo.deleteById(saved.id!!)).isTrue()
        assertThat(repo.deleteById(999L)).isFalse()
        repo.clear()
        assertThat(repo.findAll()).isEmpty()
    }

    @Test
    fun `jpa repository adapter delegates cleanly`() {
        val inner = Mockito.mock(JpaLocalGoodsListingRepositoryInner::class.java)
        val adapter = JpaLocalGoodsListingRepositoryAdapter(inner)
        val entity = LocalGoodsListing().apply {
            id = 10L
            shopCode = "MEDUSA"
            platformSku = "SWEATSHIRT-S"
            salesPlatform = SalesPlatform.INDEPENDENT
            salesStatus = SalesStatus.ON_SALE
        }
        val pageable = PageRequest.of(0, 10)

        Mockito.`when`(inner.save(entity)).thenReturn(entity)
        Mockito.`when`(inner.findById(10L)).thenReturn(Optional.of(entity))
        Mockito.`when`(inner.findAll()).thenReturn(listOf(entity))
        Mockito.`when`(inner.findAll(pageable)).thenReturn(PageImpl(listOf(entity), pageable, 1))
        Mockito.`when`(inner.existsById(10L)).thenReturn(true)
        Mockito.`when`(inner.existsById(11L)).thenReturn(false)
        Mockito.`when`(inner.findByShopCodeAndPlatformSku("MEDUSA", "SWEATSHIRT-S")).thenReturn(entity)
        Mockito.`when`(inner.findBySalesStatusOrderByShopCodeAscPlatformSkuAsc(SalesStatus.ON_SALE)).thenReturn(listOf(entity))

        assertThat(adapter.save(entity)).isSameAs(entity)
        assertThat(adapter.findById(10L)).isSameAs(entity)
        assertThat(adapter.findAll()).containsExactly(entity)
        assertThat(adapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(adapter.findByShopCodeAndPlatformSku(" medusa ", " SWEATSHIRT-S ")).isSameAs(entity)
        assertThat(adapter.findBySalesStatus(SalesStatus.ON_SALE)).containsExactly(entity)
        assertThat(adapter.deleteById(10L)).isTrue()
        assertThat(adapter.deleteById(11L)).isFalse()
        adapter.clear()
        Mockito.verify(inner).deleteById(10L)
        Mockito.verify(inner).deleteAllInBatch()
    }
}
