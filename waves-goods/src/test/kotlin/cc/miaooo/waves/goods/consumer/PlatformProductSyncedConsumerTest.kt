package cc.miaooo.waves.goods.consumer

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.common.event.PlatformProductSyncedPayload
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.entity.Sku
import cc.miaooo.waves.goods.repository.InMemoryGoodsRepository
import cc.miaooo.waves.goods.service.AttributeDefService
import cc.miaooo.waves.goods.service.AttributeGroupService
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.SkuService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class PlatformProductSyncedConsumerTest {

    private fun payload(
        platformSku: String = "SWEATSHIRT-S",
        status: String = "published",
        title: String = "Sweatshirt",
        variantTitle: String? = "S",
    ) = PlatformProductSyncedPayload(
        shopCode = "medusa",
        salesPlatform = SalesPlatform.INDEPENDENT,
        externalProductId = "prod_1",
        externalVariantId = "var_1",
        platformSku = platformSku,
        title = title,
        variantTitle = variantTitle,
        externalStatus = status,
    )

    @Test
    fun `creates DRAFT without sku when autoBindSku disabled and never overwrites bound sku`() {
        val repo = InMemoryGoodsRepository()
        val skuService = Mockito.mock(SkuService::class.java)
        val events = mutableListOf<DomainEvent<*, *>>()
        val publisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) { events.add(event) }
        }
        val service = GoodsService(
            goodsRepository = repo,
            attributeDefService = Mockito.mock(AttributeDefService::class.java),
            attributeGroupService = Mockito.mock(AttributeGroupService::class.java),
            skuService = skuService,
            eventPublisher = publisher,
        )
        val consumer = PlatformProductSyncedConsumer(service, autoBindSku = false)

        consumer.onPlatformProductSynced(PlatformProductSynced("MEDUSA:SWEATSHIRT-S", payload()))
        val created = repo.findByShopCodeAndPlatformSku("MEDUSA", "SWEATSHIRT-S")!!
        assertThat(created.salesStatus).isEqualTo(SalesStatus.DRAFT)
        assertThat(created.relatedSkuCode).isNull()
        assertThat(created.name).isEqualTo("Sweatshirt - S")
        assertThat(events).isEmpty()

        // Operator manually binds SKU and puts ON_SALE
        created.relatedSkuCode = "INT-SKU-01"
        created.salesStatus = SalesStatus.ON_SALE
        repo.save(created)

        // Update with draft external status -> turns OFF_SALE, preserves relatedSkuCode
        consumer.onPlatformProductSynced(PlatformProductSynced("MEDUSA:SWEATSHIRT-S", payload(status = "draft", title = "New Title", variantTitle = null)))
        val updated = repo.findByShopCodeAndPlatformSku("MEDUSA", "SWEATSHIRT-S")!!
        assertThat(updated.relatedSkuCode).isEqualTo("INT-SKU-01")
        assertThat(updated.name).isEqualTo("New Title")
        assertThat(updated.salesStatus).isEqualTo(SalesStatus.OFF_SALE)
        assertThat(events.single()).isInstanceOf(GoodsListingChanged::class.java)
    }

    @Test
    fun `autoBindSku links matching internal sku and publishes GoodsListingChanged`() {
        val repo = InMemoryGoodsRepository()
        val skuService = Mockito.mock(SkuService::class.java)
        Mockito.`when`(skuService.findBySkuCode("SWEATSHIRT-M")).thenReturn(Sku().apply { skuCode = "SWEATSHIRT-M" })
        val events = mutableListOf<DomainEvent<*, *>>()
        val publisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) { events.add(event) }
        }
        val service = GoodsService(
            goodsRepository = repo,
            attributeDefService = Mockito.mock(AttributeDefService::class.java),
            attributeGroupService = Mockito.mock(AttributeGroupService::class.java),
            skuService = skuService,
            eventPublisher = publisher,
        )
        val consumer = PlatformProductSyncedConsumer(service, autoBindSku = true)

        consumer.onPlatformProductSynced(PlatformProductSynced("MEDUSA:SWEATSHIRT-M", payload(platformSku = "SWEATSHIRT-M")))
        val created: Goods = repo.findByShopCodeAndPlatformSku("MEDUSA", "SWEATSHIRT-M")!!
        assertThat(created.salesStatus).isEqualTo(SalesStatus.ON_SALE)
        assertThat(created.relatedSkuCode).isEqualTo("SWEATSHIRT-M")
        assertThat(events).hasSize(1)
        assertThat(events.single()).isInstanceOf(GoodsListingChanged::class.java)
    }
}
