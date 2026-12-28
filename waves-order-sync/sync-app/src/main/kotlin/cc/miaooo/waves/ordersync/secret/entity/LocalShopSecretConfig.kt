package cc.miaooo.waves.ordersync.secret.entity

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
    name = "local_shop_secret_config",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_local_shop_secret_shop_code", columnNames = ["shop_code"]),
    ],
)
class LocalShopSecretConfig : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "shop_name", nullable = false, length = 128)
    var shopName: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "status", nullable = false)
    var status: Int = 1

    @Column(name = "authorized", nullable = false)
    var authorized: Boolean = false

    @Column(name = "secret_config_json", columnDefinition = "TEXT")
    var secretConfigJson: String? = null
}
