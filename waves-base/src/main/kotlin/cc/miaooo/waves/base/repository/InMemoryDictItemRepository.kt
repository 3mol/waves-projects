package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.DictItem
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryDictItemRepository : InMemoryRepository<DictItem>(), DictItemRepository {

    override fun findByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): DictItem? =
        store.values.find { it.dictTypeCode == dictTypeCode && it.itemCode == itemCode }

    override fun existsByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): Boolean =
        store.values.any { it.dictTypeCode == dictTypeCode && it.itemCode == itemCode }

    override fun findByDictTypeCode(dictTypeCode: String, status: Int?): List<DictItem> =
        store.values
            .filter { it.dictTypeCode == dictTypeCode && (status == null || it.status == status) }
            .sortedWith(compareBy<DictItem> { it.sortOrder }.thenBy { it.itemCode })
}
