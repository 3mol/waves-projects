package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTransferInTransitCostRepository :
    InMemoryRepository<TransferInTransitCost>(),
    TransferInTransitCostRepository {

    override fun findByShipmentCodeAndSkuCode(shipmentCode: String, skuCode: String): TransferInTransitCost? =
        store.values.find { it.shipmentCode == shipmentCode && it.skuCode == skuCode }

    override fun findByShipmentCode(shipmentCode: String): List<TransferInTransitCost> =
        store.values.filter { it.shipmentCode == shipmentCode }.sortedBy { it.skuCode }

    override fun findByTransferOrderCodeAndStatus(
        transferOrderCode: String,
        status: TransferTransitCostStatus,
    ): List<TransferInTransitCost> =
        store.values
            .filter { it.transferOrderCode == transferOrderCode && it.status == status }
            .sortedWith(compareBy({ it.shipmentCode }, { it.skuCode }))

    override fun search(
        shipmentCode: String?,
        transferOrderCode: String?,
        toWarehouseCode: String?,
        status: TransferTransitCostStatus?,
        pageable: Pageable,
    ): Page<TransferInTransitCost> {
        val ship = shipmentCode?.trim()?.takeIf { it.isNotEmpty() }
        val toOrder = transferOrderCode?.trim()?.takeIf { it.isNotEmpty() }
        val toWh = toWarehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { ship == null || it.shipmentCode == ship }
            .filter { toOrder == null || it.transferOrderCode == toOrder }
            .filter { toWh == null || it.toWarehouseCode == toWh }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
