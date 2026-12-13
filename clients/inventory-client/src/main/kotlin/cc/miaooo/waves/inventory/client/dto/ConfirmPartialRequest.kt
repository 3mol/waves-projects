package cc.miaooo.waves.inventory.client.dto

import cc.miaooo.waves.common.dto.SkuQty

data class ConfirmPartialRequest(
    val items: List<SkuQty>,
    // 阶段 3 第 3 站：调拨交运时透传货件与目的仓，供 waves-inventory 把出库成本精准挂到在途台账；
    // 新增字段可空且默认 null，老调用方 ConfirmPartialRequest(items) 与旧版 JSON 均不受影响
    val shipmentCode: String? = null,
    val destinationWarehouseCode: String? = null,
)
