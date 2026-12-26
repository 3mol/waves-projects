package cc.miaooo.waves.ordersync.report.repository

import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.report.entity.InventoryReportRecord
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryReportRecordRepository : Repository<InventoryReportRecord, Long> {
    fun findByReportRequestId(reportRequestId: String): InventoryReportRecord?
    fun search(
        shopCode: String?,
        platformSku: String?,
        status: InventoryReportStatus?,
        pageable: Pageable,
    ): Page<InventoryReportRecord>
}
