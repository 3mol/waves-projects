package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.InventoryTxType

/**
 * 物理可用库存变动事件（`waves-inventory` 域内消费防抖重算）。
 * Topic = `InventoryAvailableChanged`，Key = `skuCode`。
 */
class InventoryAvailableChanged(
    override val aggregateId: String,
    override val payload: InventoryAvailableChangedPayload,
) : DomainEvent<String, InventoryAvailableChangedPayload>()

data class InventoryAvailableChangedPayload(
    val warehouseCode: String,
    val skuCode: String,
    val txType: InventoryTxType,
    val availableBefore: Int,
    val availableAfter: Int,
    val referenceCode: String,
    val referenceType: String,
)
