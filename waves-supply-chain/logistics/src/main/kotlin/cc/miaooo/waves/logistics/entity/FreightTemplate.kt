package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

@Entity
@Table(
    name = "freight_template",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["code"]),
        UniqueConstraint(columnNames = ["channel_code", "destination_zone"]),
    ],
)
class FreightTemplate : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(name = "channel_code", nullable = false)
    var channelCode: String = ""

    @Column(name = "destination_zone", nullable = false)
    var destinationZone: String = ""

    @Column(name = "first_weight", nullable = false, precision = 19, scale = 4)
    var firstWeight: BigDecimal = BigDecimal.ZERO

    @Column(name = "first_weight_price", nullable = false, precision = 19, scale = 4)
    var firstWeightPrice: BigDecimal = BigDecimal.ZERO

    @Column(name = "additional_weight", nullable = false, precision = 19, scale = 4)
    var additionalWeight: BigDecimal = BigDecimal.ZERO

    @Column(name = "additional_weight_price", nullable = false, precision = 19, scale = 4)
    var additionalWeightPrice: BigDecimal = BigDecimal.ZERO
}
