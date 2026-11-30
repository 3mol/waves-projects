package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.DictType
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface DictTypeRepository : Repository<DictType, Long> {
    fun findByCode(code: String): DictType?
    fun existsByCode(code: String): Boolean
    fun search(status: Int?, keyword: String?, pageable: Pageable): Page<DictType>
}
