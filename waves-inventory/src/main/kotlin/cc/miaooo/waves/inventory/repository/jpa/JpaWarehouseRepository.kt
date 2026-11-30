package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaWarehouseRepositoryInner : JpaRepository<Warehouse, Long> {
    fun findByCode(code: String): Warehouse?
    fun existsByCode(code: String): Boolean
    fun findByType(type: WarehouseType, pageable: Pageable): Page<Warehouse>

    @Query(
        """
        SELECT w FROM Warehouse w
        WHERE (:type IS NULL OR w.type = :type)
          AND (:countryCode IS NULL OR w.countryCode = :countryCode)
          AND (:regionCode IS NULL OR w.regionCode = :regionCode)
        ORDER BY w.id DESC
        """,
    )
    fun search(
        @Param("type") type: WarehouseType?,
        @Param("countryCode") countryCode: String?,
        @Param("regionCode") regionCode: String?,
        pageable: Pageable,
    ): Page<Warehouse>
}

@Repository
@Profile("db")
class JpaWarehouseRepositoryAdapter(
    private val inner: JpaWarehouseRepositoryInner,
) : WarehouseRepository {

    override fun save(entity: Warehouse): Warehouse = inner.save(entity)
    override fun findById(id: Long): Warehouse? = inner.findById(id).orElse(null)
    override fun findAll(): List<Warehouse> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Warehouse> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): Warehouse? = inner.findByCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)

    override fun findByType(type: WarehouseType, pageable: Pageable): Page<Warehouse> =
        inner.findByType(type, pageable)

    override fun search(
        type: WarehouseType?,
        countryCode: String?,
        regionCode: String?,
        pageable: Pageable,
    ): Page<Warehouse> = inner.search(type, countryCode, regionCode, pageable)
}
