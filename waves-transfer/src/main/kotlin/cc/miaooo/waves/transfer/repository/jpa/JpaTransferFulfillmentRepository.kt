package cc.miaooo.waves.transfer.repository.jpa

import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.transfer.entity.TransferFulfillment
import cc.miaooo.waves.transfer.repository.TransferFulfillmentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaTransferFulfillmentRepositoryInner : JpaRepository<TransferFulfillment, Long> {
    fun findByFulfillmentCode(code: String): TransferFulfillment?
    fun existsByFulfillmentCode(code: String): Boolean
    fun existsByBoxesBoxCode(boxCode: String): Boolean
    fun findByBoxesBoxCode(@Param("boxCode") boxCode: String): TransferFulfillment?
    fun findByStatusIn(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment>
    fun findByStatusIn(
        statuses: List<TransferFulfillmentStatus>,
        pageable: Pageable,
    ): Page<TransferFulfillment>

    fun countByStatus(status: TransferFulfillmentStatus): Long
}

@Repository
@Profile("db")
class JpaTransferFulfillmentRepositoryAdapter(
    private val inner: JpaTransferFulfillmentRepositoryInner,
) : TransferFulfillmentRepository {

    override fun save(entity: TransferFulfillment): TransferFulfillment = inner.save(entity)

    override fun findById(id: Long): TransferFulfillment? = inner.findById(id).orElse(null)

    override fun findAll(): List<TransferFulfillment> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<TransferFulfillment> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): TransferFulfillment? = inner.findByFulfillmentCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByFulfillmentCode(code)

    override fun existsBoxCode(boxCode: String): Boolean = inner.existsByBoxesBoxCode(boxCode)

    override fun findByBoxCode(boxCode: String): TransferFulfillment? = inner.findByBoxesBoxCode(boxCode)

    override fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment> =
        inner.findByStatusIn(statuses)

    override fun findByStatusIn(
        statuses: List<TransferFulfillmentStatus>,
        pageable: Pageable,
    ): Page<TransferFulfillment> = inner.findByStatusIn(statuses, pageable)

    override fun countByStatus(status: TransferFulfillmentStatus): Long = inner.countByStatus(status)
}
