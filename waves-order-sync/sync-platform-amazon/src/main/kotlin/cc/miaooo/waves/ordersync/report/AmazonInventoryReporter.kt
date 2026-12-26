package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.SalesPlatform
import org.springframework.stereotype.Component

/**
 * Amazon SP-API 可售库存上报占位适配器。
 */
@Component
class AmazonInventoryReporter(
    private val properties: AmazonInventoryReportProperties,
) : InventoryReporter {

    override val platform: SalesPlatform = SalesPlatform.AMAZON

    override val enabled: Boolean
        get() = properties.enabled

    override val adapterName: String = "AmazonInventoryReporter"

    override fun report(command: InventoryReportCommand): InventoryReportReceipt {
        throw UnsupportedOperationException(
            "AmazonInventoryReporter 当前为占位未启用，接入真实 Amazon SP-API 时替换 report() 为 Listings/Feeds Inventory Update 调用",
        )
    }
}
