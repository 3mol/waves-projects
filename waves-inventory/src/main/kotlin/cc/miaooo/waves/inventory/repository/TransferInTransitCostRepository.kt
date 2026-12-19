package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface TransferInTransitCostRepository : Repository<TransferInTransitCost, Long> {
    fun findByShipmentCodeAndSkuCode(shipmentCode: String, skuCode: String): TransferInTransitCost?
    fun findByShipmentCode(shipmentCode: String): List<TransferInTransitCost>
    fun findByTransferOrderCodeAndStatus(
        transferOrderCode: String,
        status: TransferTransitCostStatus,
    ): List<TransferInTransitCost>
    fun search(
        shipmentCode: String?,
        transferOrderCode: String?,
        toWarehouseCode: String?,
        status: TransferTransitCostStatus?,
        pageable: Pageable,
    ): Page<TransferInTransitCost>
}
