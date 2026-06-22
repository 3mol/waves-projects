package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ChannelType

class LogisticsChannel : BaseEntity() {
    var code: String = ""
    var name: String = ""
    var carrier: String = ""
    var type: ChannelType = ChannelType.INTERNATIONAL_EXPRESS
    var supportedLogisticsAttributes: MutableList<String> = mutableListOf()
    var enabled: Boolean = true
}
