package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.Package
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPackageRepository : InMemoryRepository<Package>(), PackageRepository {

    override fun findByCode(code: String): Package? =
        store.values.find { it.packageCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.packageCode == code }

    override fun listByFulfillmentCode(fulfillmentOrderCode: String): List<Package> =
        store.values.filter { it.fulfillmentOrderCode == fulfillmentOrderCode }.toList()

    override fun findByStatusIn(
        statuses: List<PackageStatus>,
        pageable: Pageable,
    ): Page<Package> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: PackageStatus): Long =
        store.values.count { it.status == status }.toLong()

    /**
     * 「按编码查 + 插入」整体为一个临界区（#23），语义见 [PackageRepository.saveIfAbsent]。
     */
    override fun saveIfAbsent(entity: Package): Package = synchronized(store) {
        store.values.find { it.packageCode == entity.packageCode } ?: save(entity)
    }
}
