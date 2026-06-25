package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.TransferStatus
import java.time.LocalDateTime

class TransferOrder : BaseEntity() {
    var transferOrderCode: String = ""
    var fromWarehouseCode: String = ""
    var toWarehouseCode: String = ""
    var status: TransferStatus = TransferStatus.DRAFT
    var items: MutableList<TransferItem> = mutableListOf()
    var boxes: MutableList<Box> = mutableListOf()
    var outboundOrderCode: String? = null
    var remark: String? = null
    var confirmedAt: LocalDateTime? = null
    var completedAt: LocalDateTime? = null
    var cancelledAt: LocalDateTime? = null
}

class TransferItem(
    var id: Long? = null,
    var transferOrderCode: String = "",
    var skuCode: String = "",
    var quantity: Int = 0,
    var dispatchedQuantity: Int = 0,
    var deliveredQuantity: Int = 0
)

class Box(
    var id: Long? = null,
    var boxCode: String = "",
    var transferOrderCode: String = "",
    var items: MutableList<BoxItem> = mutableListOf(),
    var status: BoxStatus = BoxStatus.CREATED,
    var shipmentCode: String? = null,
    var dispatchedAt: LocalDateTime? = null,
    var deliveredAt: LocalDateTime? = null
)

class BoxItem(
    var id: Long? = null,
    var skuCode: String = "",
    var quantity: Int = 0
)
