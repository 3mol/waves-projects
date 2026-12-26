package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.InventoryPushReceipt
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

data class MockPlatformStockEntry(
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val externalRequestId: String,
    val updatedAt: LocalDateTime,
)

@Component
class MockInventoryReporter(
    private val properties: MockInventoryReportProperties,
    private val clock: Clock = Clock.systemDefaultZone(),
) : PlatformInventoryPusher {

    @Autowired
    constructor(properties: MockInventoryReportProperties) : this(properties, Clock.systemDefaultZone())

    private val stocks = ConcurrentHashMap<String, MockPlatformStockEntry>()

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT

    override val enabled: Boolean
        get() = properties.enabled

    override val adapterName: String = "MockInventoryReporter"

    /**
     * Mock 上报适配器在开启后作为通用平台兜底：无真实平台适配器启用时接管全部平台/店铺。
     */
    override fun supports(platform: SalesPlatform, shopCode: String): Boolean = enabled

    override fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt {
        val normShop = command.shopCode.trim().uppercase()
        val normPlatformSku = command.platformSku.trim()
        val compositeKey = "$normShop:$normPlatformSku"

        val failSet = properties.failPlatformSkus
            .asSequence()
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        if (normPlatformSku.uppercase() in failSet || compositeKey.uppercase() in failSet) {
            throw IllegalStateException("Mock 平台拒绝可售库存上报（故障注入）: shop=$normShop, platformSku=$normPlatformSku")
        }

        val externalRequestId = "MOCK-REP-${command.reportRequestId}"
        val now = LocalDateTime.now(clock)
        stocks[compositeKey] = MockPlatformStockEntry(
            shopCode = normShop,
            platformSku = normPlatformSku,
            skuCode = command.skuCode,
            salesPlatform = command.salesPlatform,
            sellableQty = command.sellableQty,
            reportVersion = command.reportVersion,
            externalRequestId = externalRequestId,
            updatedAt = now,
        )
        return InventoryPushReceipt(
            adapterName = adapterName,
            externalRequestId = externalRequestId,
            message = "Mock 平台已应用可售数量 ${command.sellableQty}（v${command.reportVersion}）",
        )
    }

    fun listStocks(shopCode: String? = null, platformSku: String? = null): List<MockPlatformStockEntry> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normPlatformSku = platformSku?.trim()?.takeIf { it.isNotEmpty() }
        return stocks.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normPlatformSku == null || it.platformSku == normPlatformSku }
            .sortedWith(compareBy({ it.shopCode }, { it.platformSku }))
    }

    fun clear() {
        stocks.clear()
    }
}
