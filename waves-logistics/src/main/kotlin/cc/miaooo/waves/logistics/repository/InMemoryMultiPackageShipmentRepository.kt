package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryMultiPackageShipmentRepository : InMemoryRepository<MultiPackageShipment>(), MultiPackageShipmentRepository {

    override fun findByCode(code: String): MultiPackageShipment? =
        store.values.find { it.shipmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.shipmentCode == code }

    override fun existsAnyBoxCode(boxCodes: Set<String>): Boolean =
        store.values.flatMap { it.boxes }.any { it.boxCode in boxCodes }

    override fun findByStatusIn(
        statuses: List<ShipmentStatus>,
        pageable: Pageable,
    ): Page<MultiPackageShipment> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: ShipmentStatus): Long =
        store.values.count { it.status == status }.toLong()
}
