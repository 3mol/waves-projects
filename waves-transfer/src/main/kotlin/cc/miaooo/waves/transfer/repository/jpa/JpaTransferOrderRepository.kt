package cc.miaooo.waves.transfer.repository.jpa

import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaTransferOrderRepositoryInner : JpaRepository<TransferOrder, Long> {
    fun findByTransferOrderCode(code: String): TransferOrder?
    fun existsByTransferOrderCode(code: String): Boolean
    fun findByStatusIn(statuses: List<TransferStatus>): List<TransferOrder>
    fun findByStatusIn(statuses: List<TransferStatus>, pageable: Pageable): Page<TransferOrder>
    fun findByFulfillmentCodeAndStatusNotIn(fulfillmentCode: String, statuses: List<TransferStatus>): List<TransferOrder>
    fun findByTransferPlanCode(planCode: String): List<TransferOrder>
    fun countByStatus(status: TransferStatus): Long
    fun countByStatusAndFulfillmentCodeIsNull(status: TransferStatus): Long
}

@Repository
@Profile("db")
class JpaTransferOrderRepositoryAdapter(
    private val inner: JpaTransferOrderRepositoryInner,
) : TransferOrderRepository {

    override fun save(entity: TransferOrder): TransferOrder = inner.save(entity)

    override fun findById(id: Long): TransferOrder? = inner.findById(id).orElse(null)

    override fun findAll(): List<TransferOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<TransferOrder> = inner.findAll(pageable)

    override fun findByStatusIn(statuses: List<TransferStatus>, pageable: Pageable): Page<TransferOrder> =
        inner.findByStatusIn(statuses, pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): TransferOrder? = inner.findByTransferOrderCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByTransferOrderCode(code)

    override fun findByStatuses(statuses: List<TransferStatus>): List<TransferOrder> =
        inner.findByStatusIn(statuses)

    override fun findActiveByFulfillmentCode(fulfillmentCode: String): List<TransferOrder> =
        inner.findByFulfillmentCodeAndStatusNotIn(
            fulfillmentCode,
            listOf(TransferStatus.CANCELLED, TransferStatus.COMPLETED),
        )

    override fun findByPlanCode(planCode: String): List<TransferOrder> =
        inner.findByTransferPlanCode(planCode)

    override fun countByStatus(status: TransferStatus): Long = inner.countByStatus(status)

    override fun countByStatusAndFulfillmentCodeIsNull(status: TransferStatus): Long =
        inner.countByStatusAndFulfillmentCodeIsNull(status)
}
