package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.inventory.entity.CostAccountingPeriod
import cc.miaooo.waves.inventory.repository.CostAccountingPeriodRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaCostAccountingPeriodRepositoryInner : JpaRepository<CostAccountingPeriod, Long> {
    fun findByPeriodKey(periodKey: String): CostAccountingPeriod?
    fun findAllByOrderByPeriodKeyDesc(): List<CostAccountingPeriod>
    fun findFirstByStatusOrderByPeriodKeyDesc(status: AccountingPeriodStatus): CostAccountingPeriod?

    @Query(
        "SELECT COUNT(p) > 0 FROM CostAccountingPeriod p WHERE p.periodKey < :periodKey AND p.status <> :closedStatus",
    )
    fun existsEarlierNotClosed(
        @Param("periodKey") periodKey: String,
        @Param("closedStatus") closedStatus: AccountingPeriodStatus = AccountingPeriodStatus.CLOSED,
    ): Boolean
}

@Repository
@Profile("db")
class JpaCostAccountingPeriodRepositoryAdapter(
    private val inner: JpaCostAccountingPeriodRepositoryInner,
) : CostAccountingPeriodRepository {

    override fun save(entity: CostAccountingPeriod): CostAccountingPeriod = inner.save(entity)
    override fun findById(id: Long): CostAccountingPeriod? = inner.findById(id).orElse(null)
    override fun findAll(): List<CostAccountingPeriod> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<CostAccountingPeriod> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByPeriodKey(periodKey: String): CostAccountingPeriod? =
        inner.findByPeriodKey(periodKey)

    override fun findAllOrderByPeriodKeyDesc(): List<CostAccountingPeriod> =
        inner.findAllByOrderByPeriodKeyDesc()

    override fun findLatestClosed(): CostAccountingPeriod? =
        inner.findFirstByStatusOrderByPeriodKeyDesc(AccountingPeriodStatus.CLOSED)

    override fun existsEarlierOpenPeriod(periodKey: String): Boolean =
        inner.existsEarlierNotClosed(periodKey, AccountingPeriodStatus.CLOSED)
}
