package cc.miaooo.waves.ordersync.report.repository.jpa

import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.ordersync.report.entity.InventoryReportRecord
import cc.miaooo.waves.ordersync.report.repository.InventoryReportRecordRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryReportRecordRepositoryInner : JpaRepository<InventoryReportRecord, Long> {
    fun findByReportRequestId(reportRequestId: String): InventoryReportRecord?

    @Query(
        """
        SELECT r FROM InventoryReportRecord r
        WHERE (:shopCode IS NULL OR r.shopCode = :shopCode)
          AND (:platformSku IS NULL OR r.platformSku = :platformSku)
          AND (:status IS NULL OR r.status = :status)
        ORDER BY r.createdAt DESC, r.id DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("platformSku") platformSku: String?,
        @Param("status") status: InventoryReportStatus?,
        pageable: Pageable,
    ): Page<InventoryReportRecord>
}

@Repository
@Profile("db")
class JpaInventoryReportRecordRepositoryAdapter(
    private val inner: JpaInventoryReportRecordRepositoryInner,
) : InventoryReportRecordRepository {

    override fun save(entity: InventoryReportRecord): InventoryReportRecord = inner.save(entity)
    override fun findById(id: Long): InventoryReportRecord? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryReportRecord> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryReportRecord> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByReportRequestId(reportRequestId: String): InventoryReportRecord? =
        inner.findByReportRequestId(reportRequestId)

    override fun search(
        shopCode: String?,
        platformSku: String?,
        status: InventoryReportStatus?,
        pageable: Pageable,
    ): Page<InventoryReportRecord> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        platformSku?.trim()?.takeIf { it.isNotEmpty() },
        status,
        pageable,
    )
}
