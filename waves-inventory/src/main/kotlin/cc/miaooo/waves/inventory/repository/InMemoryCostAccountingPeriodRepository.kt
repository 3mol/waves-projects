package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.CostAccountingPeriod
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryCostAccountingPeriodRepository :
    InMemoryRepository<CostAccountingPeriod>(),
    CostAccountingPeriodRepository {

    override fun findByPeriodKey(periodKey: String): CostAccountingPeriod? =
        store.values.find { it.periodKey == periodKey }

    override fun findAllOrderByPeriodKeyDesc(): List<CostAccountingPeriod> =
        store.values.sortedByDescending { it.periodKey }

    override fun findLatestClosed(): CostAccountingPeriod? =
        store.values
            .filter { it.status == AccountingPeriodStatus.CLOSED }
            .maxByOrNull { it.periodKey }

    override fun existsEarlierOpenPeriod(periodKey: String): Boolean =
        store.values.any { it.periodKey < periodKey && it.status != AccountingPeriodStatus.CLOSED }
}
