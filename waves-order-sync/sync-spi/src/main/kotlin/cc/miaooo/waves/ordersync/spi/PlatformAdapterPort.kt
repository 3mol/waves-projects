package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

/**
 * 所有平台能力端口的公共身份与路由基类。
 * 强制以 `(platform, shopCode)` 双维度匹配，避免同属 `INDEPENDENT` 的多店铺（如 `WAVESSHOP` 与 `MEDUSA`）串台。
 */
interface PlatformAdapterPort {
    val platform: SalesPlatform
    val enabled: Boolean
    val shopCode: String?
        get() = null
    val adapterName: String
        get() = javaClass.simpleName

    fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        this.platform == platform
}
