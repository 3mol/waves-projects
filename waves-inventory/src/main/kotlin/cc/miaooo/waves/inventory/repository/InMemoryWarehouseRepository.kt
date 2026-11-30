package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.Warehouse
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryWarehouseRepository : InMemoryRepository<Warehouse>(), WarehouseRepository {

    override fun findByCode(code: String): Warehouse? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }

    override fun findByType(type: WarehouseType, pageable: Pageable): Page<Warehouse> =
        search(type, null, null, pageable)

    override fun search(
        type: WarehouseType?,
        countryCode: String?,
        regionCode: String?,
        pageable: Pageable,
    ): Page<Warehouse> {
        val matched = store.values
            .filter { type == null || it.type == type }
            .filter { countryCode == null || it.countryCode == countryCode }
            .filter { regionCode == null || it.regionCode == regionCode }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
