package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.repository.PurchaseReturnRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaPurchaseReturnRepositoryInner : JpaRepository<PurchaseReturn, Long> {
    fun findByReturnCode(code: String): PurchaseReturn?
    fun existsByReturnCode(code: String): Boolean
    fun findByStatusIn(statuses: List<PurchaseReturnStatus>, pageable: Pageable): Page<PurchaseReturn>
    fun countByStatus(status: PurchaseReturnStatus): Long
}

@Repository
@Profile("db")
class JpaPurchaseReturnRepositoryAdapter(
    private val inner: JpaPurchaseReturnRepositoryInner,
) : PurchaseReturnRepository {

    override fun save(entity: PurchaseReturn): PurchaseReturn = inner.save(entity)
    override fun findById(id: Long): PurchaseReturn? = inner.findById(id).orElse(null)
    override fun findAll(): List<PurchaseReturn> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<PurchaseReturn> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): PurchaseReturn? = inner.findByReturnCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByReturnCode(code)

    override fun findByStatusIn(
        statuses: List<PurchaseReturnStatus>,
        pageable: Pageable,
    ): Page<PurchaseReturn> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun countByStatus(status: PurchaseReturnStatus): Long = inner.countByStatus(status)
}
