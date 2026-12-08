package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface LogicalInventoryFlowRepository : Repository<LogicalInventoryFlow, Long> {
    fun search(shopCode: String?, skuCode: String?, pageable: Pageable): Page<LogicalInventoryFlow>
}
