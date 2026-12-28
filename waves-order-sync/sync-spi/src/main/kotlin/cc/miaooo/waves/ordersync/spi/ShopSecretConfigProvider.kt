package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.ShopSecretSnapshot

/**
 * 店铺多态凭证配置只读提供者（由 `sync-app` 从 `waves-base` 内部接口缓存拉取）。
 * 保持 `sync-platform-*` 与 HTTP/认证/缓存实现彻底解耦。
 */
interface ShopSecretConfigProvider {

    fun listAll(): List<ShopSecretSnapshot>

    fun findByShopCode(shopCode: String): ShopSecretSnapshot? {
        val normalized = shopCode.trim().uppercase()
        if (normalized.isEmpty()) return null
        return listAll().firstOrNull { it.shopCode.trim().uppercase() == normalized }
    }

    fun listAuthorized(platform: SalesPlatform): List<ShopSecretSnapshot> =
        listAll().filter {
            it.status == 1 &&
                it.salesPlatform == platform &&
                it.secretConfig.authorized &&
                it.secretConfig.secret != null
        }

    fun refreshNow() {}
}

object EmptyShopSecretConfigProvider : ShopSecretConfigProvider {
    override fun listAll(): List<ShopSecretSnapshot> = emptyList()
}
