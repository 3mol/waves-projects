package cc.miaooo.waves.ordersync.listing

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.ordersync.listing.entity.LocalGoodsListing
import cc.miaooo.waves.ordersync.listing.repository.LocalGoodsListingRepository
import cc.miaooo.waves.ordersync.spi.ListingEntry
import cc.miaooo.waves.ordersync.spi.LocalGoodsListingReader
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 本地商品刊登镜像服务：
 * - 消费 Kafka `GoodsListingChanged` 幂等 Upsert `local_goods_listing`；
 * - 实现 [LocalGoodsListingReader] 端口供 Mock 同步器本地读取在售 SKU，彻底替代 `goods-client` Feign。
 */
@Service
@Transactional
class LocalGoodsListingService(
    private val repository: LocalGoodsListingRepository,
) : LocalGoodsListingReader {

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    override fun listOnSaleListings(): List<ListingEntry> =
        repository.findBySalesStatus(SalesStatus.ON_SALE).mapNotNull { entity ->
            val sku = entity.platformSku.trim()
            val shop = entity.shopCode.trim().uppercase()
            if (sku.isBlank() || shop.isBlank()) {
                null
            } else {
                ListingEntry(
                    platformSku = sku,
                    shopCode = shop,
                    salesPlatform = entity.salesPlatform,
                )
            }
        }

    fun handleListingChanged(event: GoodsListingChanged) {
        val payload = event.payload
        val shopCode = payload.shopCode.trim().uppercase()
        val platformSku = payload.platformSku.trim()
        if (shopCode.isBlank() || platformSku.isBlank()) {
            log.warn("忽略缺少 shopCode 或 platformSku 的 GoodsListingChanged 事件: eventId={}", event.eventId)
            return
        }
        val salesPlatform = runCatching {
            SalesPlatform.valueOf(payload.salesPlatform.trim().uppercase())
        }.getOrElse {
            log.warn(
                "忽略未知 salesPlatform 的 GoodsListingChanged 事件: shop={}, platformSku={}, salesPlatform={}",
                shopCode,
                platformSku,
                payload.salesPlatform,
            )
            return
        }

        val entity = repository.findByShopCodeAndPlatformSku(shopCode, platformSku)
            ?: LocalGoodsListing().apply {
                this.shopCode = shopCode
                this.platformSku = platformSku
            }
        entity.salesPlatform = salesPlatform
        entity.relatedSkuCode = payload.relatedSkuCode?.trim()?.takeIf { it.isNotEmpty() }
        entity.salesStatus = payload.salesStatus
        repository.save(entity)
    }
}
