package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface CostVarianceEntryRepository : Repository<CostVarianceEntry, Long> {
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        varianceType: CostVarianceType?,
        pageable: Pageable,
    ): Page<CostVarianceEntry>
}
