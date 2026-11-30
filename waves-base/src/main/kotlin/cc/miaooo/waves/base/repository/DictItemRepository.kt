package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.DictItem
import cc.miaooo.waves.common.repository.Repository

interface DictItemRepository : Repository<DictItem, Long> {
    fun findByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): DictItem?
    fun existsByDictTypeCodeAndItemCode(dictTypeCode: String, itemCode: String): Boolean
    fun findByDictTypeCode(dictTypeCode: String, status: Int? = null): List<DictItem>
}
