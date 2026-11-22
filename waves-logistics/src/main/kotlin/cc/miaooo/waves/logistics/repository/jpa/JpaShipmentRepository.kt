package cc.miaooo.waves.logistics.repository.jpa

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.logistics.entity.Shipment
import cc.miaooo.waves.logistics.repository.ShipmentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaShipmentRepositoryInner : JpaRepository<Shipment, Long> {
    fun findByShipmentCode(code: String): Shipment?
    fun existsByShipmentCode(code: String): Boolean
    fun existsByPackageCode(packageCode: String): Boolean
    fun findByPackageCode(packageCode: String): List<Shipment>
    fun findByStatusIn(statuses: List<ShipmentStatus>, pageable: Pageable): Page<Shipment>
    fun countByStatus(status: ShipmentStatus): Long
}

@Repository
@Profile("db")
class JpaShipmentRepositoryAdapter(
    private val inner: JpaShipmentRepositoryInner,
) : ShipmentRepository {

    override fun save(entity: Shipment): Shipment = inner.save(entity)

    override fun findById(id: Long): Shipment? = inner.findById(id).orElse(null)

    override fun findAll(): List<Shipment> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Shipment> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): Shipment? = inner.findByShipmentCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByShipmentCode(code)

    override fun existsByPackageCode(packageCode: String): Boolean =
        inner.existsByPackageCode(packageCode)

    override fun listByPackageCode(packageCode: String): List<Shipment> =
        inner.findByPackageCode(packageCode)

    override fun findByStatusIn(
        statuses: List<ShipmentStatus>,
        pageable: Pageable,
    ): Page<Shipment> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun countByStatus(status: ShipmentStatus): Long = inner.countByStatus(status)
}
