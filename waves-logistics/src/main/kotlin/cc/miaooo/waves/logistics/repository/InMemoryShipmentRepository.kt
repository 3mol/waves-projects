package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.Shipment
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryShipmentRepository : InMemoryRepository<Shipment>(), ShipmentRepository {

    override fun findByCode(code: String): Shipment? =
        store.values.find { it.shipmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.shipmentCode == code }

    override fun existsByPackageCode(packageCode: String): Boolean =
        store.values.any { it.packageCode == packageCode }

    override fun listByPackageCode(packageCode: String): List<Shipment> =
        store.values.filter { it.packageCode == packageCode }.toList()

    override fun findByStatusIn(
        statuses: List<ShipmentStatus>,
        pageable: Pageable,
    ): Page<Shipment> {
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
