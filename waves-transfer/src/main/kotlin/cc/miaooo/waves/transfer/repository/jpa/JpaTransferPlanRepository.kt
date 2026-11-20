package cc.miaooo.waves.transfer.repository.jpa

import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaTransferPlanRepositoryInner : JpaRepository<TransferPlan, Long> {
    fun findByTransferPlanCode(code: String): TransferPlan?
    fun existsByTransferPlanCode(code: String): Boolean
    fun existsByBatchesImportTaskCode(importTaskCode: String): Boolean
    fun findByStatusIn(statuses: List<TransferPlanStatus>): List<TransferPlan>
    fun findByStatusIn(statuses: List<TransferPlanStatus>, pageable: Pageable): Page<TransferPlan>
    fun countByStatus(status: TransferPlanStatus): Long
}

@Repository
@Profile("db")
class JpaTransferPlanRepositoryAdapter(
    private val inner: JpaTransferPlanRepositoryInner,
) : TransferPlanRepository {

    override fun save(entity: TransferPlan): TransferPlan = inner.save(entity)

    override fun findById(id: Long): TransferPlan? = inner.findById(id).orElse(null)

    override fun findAll(): List<TransferPlan> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<TransferPlan> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): TransferPlan? = inner.findByTransferPlanCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByTransferPlanCode(code)

    override fun existsByImportTaskCode(importTaskCode: String): Boolean =
        inner.existsByBatchesImportTaskCode(importTaskCode)

    override fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan> =
        inner.findByStatusIn(statuses)

    override fun findByStatusIn(statuses: List<TransferPlanStatus>, pageable: Pageable): Page<TransferPlan> =
        inner.findByStatusIn(statuses, pageable)

    override fun countByStatus(status: TransferPlanStatus): Long = inner.countByStatus(status)
}
