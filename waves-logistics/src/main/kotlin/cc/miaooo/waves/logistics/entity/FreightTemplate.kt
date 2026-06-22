package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import java.math.BigDecimal

class FreightTemplate : BaseEntity() {
    var code: String = ""
    var channelCode: String = ""
    var destinationZone: String = ""
    var firstWeight: BigDecimal = BigDecimal.ZERO
    var firstWeightPrice: BigDecimal = BigDecimal.ZERO
    var additionalWeight: BigDecimal = BigDecimal.ZERO
    var additionalWeightPrice: BigDecimal = BigDecimal.ZERO
}
