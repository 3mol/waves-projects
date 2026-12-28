package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

/**
 * 支持多店铺动态凭据的适配器可选扩展接口。
 * 独立于 [PlatformAdapterPort] 以免在现有 Mockito mock 上依赖 Kotlin 接口默认方法。
 */
interface MultiShopAdapterPort : PlatformAdapterPort {
    fun activeShopCodes(): List<String>
    fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean
}

interface MultiShopOrderPuller : PlatformOrderPuller, MultiShopAdapterPort {
    fun adapterKeyFor(shopCode: String): String
    fun pullOrders(shopCode: String, cursor: SyncCursor?, limit: Int): OrderPullBatch
}

interface MultiShopProductPuller : PlatformProductPuller, MultiShopAdapterPort {
    fun adapterKeyFor(shopCode: String): String
    fun pullProducts(shopCode: String, cursor: SyncCursor?, limit: Int): ProductPullBatch
    fun pullProductsBySkus(shopCode: String, skus: Set<String>): List<RawExternalProduct>
}

fun PlatformAdapterPort.isEnabledForShop(platform: SalesPlatform, shopCode: String): Boolean =
    if (this is MultiShopAdapterPort) {
        isEnabledFor(platform, shopCode)
    } else {
        enabled && supports(platform, shopCode)
    }

fun PlatformAdapterPort.resolveActiveShopCodes(): List<String> =
    if (this is MultiShopAdapterPort) {
        activeShopCodes()
    } else if (enabled) {
        listOfNotNull(shopCode)
    } else {
        emptyList()
    }
