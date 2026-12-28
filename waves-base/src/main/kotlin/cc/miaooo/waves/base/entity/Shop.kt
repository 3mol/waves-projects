package cc.miaooo.waves.base.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "shop",
    uniqueConstraints = [UniqueConstraint(name = "uk_shop_code", columnNames = ["shop_code"])],
)
class Shop : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "shop_name", nullable = false, length = 128)
    var shopName: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.AMAZON

    @Column(name = "country_code", length = 2)
    var countryCode: String? = null

    @Column(name = "status", nullable = false)
    var status: Int = 1

    @Column(name = "platform_config_json", columnDefinition = "TEXT")
    var platformConfigJson: String? = null

    @Column(name = "secret_config_json", columnDefinition = "TEXT")
    var secretConfigJson: String? = null
}
