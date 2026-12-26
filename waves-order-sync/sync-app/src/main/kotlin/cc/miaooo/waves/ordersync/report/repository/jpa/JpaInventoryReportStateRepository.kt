package cc.miaooo.waves.ordersync.report.repository.jpa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.report.entity.InventoryReportState
import cc.miaooo.waves.ordersync.report.repository.InventoryReportStateRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryReportStateRepositoryInner : JpaRepository<InventoryReportState, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): InventoryReportState?

    @Query(
        """
        SELECT s FROM InventoryReportState s
        WHERE (:shopCode IS NULL OR s.shopCode = :shopCode)
          AND (:platformSku IS NULL OR s.platformSku = :platformSku)
          AND (:salesPlatform IS NULL OR s.salesPlatform = :salesPlatform)
        ORDER BY s.shopCode ASC, s.platformSku ASC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("platformSku") platformSku: String?,
        @Param("salesPlatform") salesPlatform: SalesPlatform?,
        pageable: Pageable,
    ): Page<InventoryReportState>
}

@Repository
@Profile("db")
class JpaInventoryReportStateRepositoryAdapter(
    private val inner: JpaInventoryReportStateRepositoryInner,
) : InventoryReportStateRepository {

    override fun save(entity: InventoryReportState): InventoryReportState = inner.save(entity)
    override fun findById(id: Long): InventoryReportState? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryReportState> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryReportState> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): InventoryReportState? =
        inner.findByShopCodeAndPlatformSku(shopCode, platformSku)

    override fun search(
        shopCode: String?,
        platformSku: String?,
        salesPlatform: SalesPlatform?,
        pageable: Pageable,
    ): Page<InventoryReportState> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        platformSku?.trim()?.takeIf { it.isNotEmpty() },
        salesPlatform,
        pageable,
    )
}
