package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.CostAccountingPeriod

interface CostAccountingPeriodRepository : Repository<CostAccountingPeriod, Long> {
    fun findByPeriodKey(periodKey: String): CostAccountingPeriod?
    fun findAllOrderByPeriodKeyDesc(): List<CostAccountingPeriod>
    fun findLatestClosed(): CostAccountingPeriod?
    fun existsEarlierOpenPeriod(periodKey: String): Boolean
}
