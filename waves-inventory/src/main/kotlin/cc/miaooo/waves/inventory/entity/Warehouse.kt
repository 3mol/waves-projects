package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.WarehouseType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "warehouse",
    uniqueConstraints = [UniqueConstraint(columnNames = ["code"])],
)
class Warehouse : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Column(nullable = false)
    var address: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var type: WarehouseType = WarehouseType.SELF_OWNED

    @Column(name = "country_code", length = 2)
    var countryCode: String? = null

    @Column(name = "region_code", length = 32)
    var regionCode: String? = null

    @Column(nullable = false)
    var status: Int = 1
}
