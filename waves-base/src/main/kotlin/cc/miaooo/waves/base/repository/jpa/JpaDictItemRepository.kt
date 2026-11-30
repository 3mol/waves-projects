package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.DictItem
import cc.miaooo.waves.base.repository.DictItemRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaDictItemRepositoryInner : JpaRepository<DictItem, Long> {
    fun findByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): DictItem?
    fun existsByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): Boolean
    fun findByDictTypeCodeOrderBySortOrderAscItemCodeAsc(dictTypeCode: String): List<DictItem>
    fun findByDictTypeCodeAndStatusOrderBySortOrderAscItemCodeAsc(dictTypeCode: String, status: Int): List<DictItem>
}

@Repository
@Profile("db")
class JpaDictItemRepositoryAdapter(
    private val inner: JpaDictItemRepositoryInner,
) : DictItemRepository {

    override fun save(entity: DictItem): DictItem = inner.save(entity)
    override fun findById(id: Long): DictItem? = inner.findById(id).orElse(null)
    override fun findAll(): List<DictItem> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<DictItem> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): DictItem? =
        inner.findByDictTypeCodeAndItemCode(dictTypeCode, itemCode)

    override fun existsByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): Boolean =
        inner.existsByDictTypeCodeAndItemCode(dictTypeCode, itemCode)

    override fun findByDictTypeCode(dictTypeCode: String, status: Int?): List<DictItem> =
        if (status == null) {
            inner.findByDictTypeCodeOrderBySortOrderAscItemCodeAsc(dictTypeCode)
        } else {
            inner.findByDictTypeCodeAndStatusOrderBySortOrderAscItemCodeAsc(dictTypeCode, status)
        }
}
