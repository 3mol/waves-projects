package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaCostVarianceEntryRepositoryInner : JpaRepository<CostVarianceEntry, Long> {
    @Query(
        """
        SELECT v FROM CostVarianceEntry v
        WHERE (:warehouseCode IS NULL OR v.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR v.skuCode = :skuCode)
          AND (:periodKey IS NULL OR v.periodKey = :periodKey)
          AND (:varianceType IS NULL OR v.varianceType = :varianceType)
        ORDER BY v.id DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("periodKey") periodKey: String?,
        @Param("varianceType") varianceType: CostVarianceType?,
        pageable: Pageable,
    ): Page<CostVarianceEntry>
}

@Repository
@Profile("db")
class JpaCostVarianceEntryRepositoryAdapter(
    private val inner: JpaCostVarianceEntryRepositoryInner,
) : CostVarianceEntryRepository {

    override fun save(entity: CostVarianceEntry): CostVarianceEntry = inner.save(entity)
    override fun findById(id: Long): CostVarianceEntry? = inner.findById(id).orElse(null)
    override fun findAll(): List<CostVarianceEntry> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<CostVarianceEntry> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        varianceType: CostVarianceType?,
        pageable: Pageable,
    ): Page<CostVarianceEntry> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        periodKey?.trim()?.takeIf { it.isNotEmpty() },
        varianceType,
        pageable,
    )
}
