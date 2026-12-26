package cc.miaooo.waves.ordersync.report.repository

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.report.entity.InventoryReportState
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryReportStateRepository : Repository<InventoryReportState, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): InventoryReportState?
    fun search(
        shopCode: String?,
        platformSku: String?,
        salesPlatform: SalesPlatform?,
        pageable: Pageable,
    ): Page<InventoryReportState>
}
