package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.DictType
import cc.miaooo.waves.base.repository.DictTypeRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaDictTypeRepositoryInner : JpaRepository<DictType, Long> {
    fun findByCode(code: String): DictType?
    fun existsByCode(code: String): Boolean

    @Query(
        """
        SELECT d FROM DictType d
        WHERE (:status IS NULL OR d.status = :status)
          AND (:keyword IS NULL OR LOWER(d.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(d.name) LIKE LOWER(CONCAT('%', :keyword, '%')))
        ORDER BY d.code ASC
        """,
    )
    fun search(
        @Param("status") status: Int?,
        @Param("keyword") keyword: String?,
        pageable: Pageable,
    ): Page<DictType>
}

@Repository
@Profile("db")
class JpaDictTypeRepositoryAdapter(
    private val inner: JpaDictTypeRepositoryInner,
) : DictTypeRepository {

    override fun save(entity: DictType): DictType = inner.save(entity)
    override fun findById(id: Long): DictType? = inner.findById(id).orElse(null)
    override fun findAll(): List<DictType> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<DictType> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): DictType? = inner.findByCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)
    override fun search(status: Int?, keyword: String?, pageable: Pageable): Page<DictType> =
        inner.search(status, keyword?.trim()?.takeIf { it.isNotEmpty() }, pageable)
}
