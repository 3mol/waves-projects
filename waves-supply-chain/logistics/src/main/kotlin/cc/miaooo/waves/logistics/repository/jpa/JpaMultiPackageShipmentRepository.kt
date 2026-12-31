package cc.miaooo.waves.logistics.repository.jpa

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.logistics.entity.MultiPackageShipmentBox
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import cc.miaooo.waves.logistics.repository.MultiPackageShipmentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaMultiPackageShipmentRepositoryInner : JpaRepository<MultiPackageShipment, Long> {
    fun findByShipmentCode(code: String): MultiPackageShipment?
    fun existsByShipmentCode(code: String): Boolean
    fun findByStatusIn(statuses: List<ShipmentStatus>, pageable: Pageable): Page<MultiPackageShipment>
    fun countByStatus(status: ShipmentStatus): Long
}

interface JpaMultiPackageShipmentBoxRepositoryInner : JpaRepository<MultiPackageShipmentBox, Long> {
    fun existsByBoxCodeIn(boxCodes: Collection<String>): Boolean
}

@Repository
@Profile("db")
class JpaMultiPackageShipmentRepositoryAdapter(
    private val inner: JpaMultiPackageShipmentRepositoryInner,
    private val boxInner: JpaMultiPackageShipmentBoxRepositoryInner,
) : MultiPackageShipmentRepository {

    override fun save(entity: MultiPackageShipment): MultiPackageShipment = inner.save(entity)

    override fun findById(id: Long): MultiPackageShipment? = inner.findById(id).orElse(null)

    override fun findAll(): List<MultiPackageShipment> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<MultiPackageShipment> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): MultiPackageShipment? = inner.findByShipmentCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByShipmentCode(code)

    override fun existsAnyBoxCode(boxCodes: Set<String>): Boolean =
        if (boxCodes.isEmpty()) false else boxInner.existsByBoxCodeIn(boxCodes)

    override fun findByStatusIn(
        statuses: List<ShipmentStatus>,
        pageable: Pageable,
    ): Page<MultiPackageShipment> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun countByStatus(status: ShipmentStatus): Long = inner.countByStatus(status)
}
