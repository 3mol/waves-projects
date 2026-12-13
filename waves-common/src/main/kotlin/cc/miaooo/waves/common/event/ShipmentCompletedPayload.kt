package cc.miaooo.waves.common.event

import java.math.BigDecimal

data class ShipmentCompletedPayload(
    val shipmentCode: String,
    val destinationWarehouseCode: String,
    val boxes: List<ShipmentBoxPayload>,
    // 阶段 3 第 3 站：多包裹货件头程运费，供 waves-inventory 在目的仓签收时资本化进入存货成本；
    // 新字段只追加在末尾并带默认值，旧版 JSON（无运费字段）反序列化不受影响
    val freight: BigDecimal? = null,
    val freightCurrency: String = "CNY",
    val freightExchangeRate: BigDecimal? = null,
)

data class ShipmentBoxPayload(
    val boxCode: String,
    val transferOrderCode: String,
    val items: List<TransferItemSnapshot>,
)
