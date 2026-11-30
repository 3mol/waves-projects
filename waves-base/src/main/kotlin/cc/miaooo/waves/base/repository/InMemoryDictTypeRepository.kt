package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.DictType
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryDictTypeRepository : InMemoryRepository<DictType>(), DictTypeRepository {

    override fun findByCode(code: String): DictType? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }

    override fun search(status: Int?, keyword: String?, pageable: Pageable): Page<DictType> {
        val kw = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { status == null || it.status == status }
            .filter {
                kw == null ||
                    it.code.lowercase().contains(kw) ||
                    it.name.lowercase().contains(kw)
            }
            .sortedBy { it.code }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
