package cc.miaooo.waves.ordersync.listing.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "local_goods_listing",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_local_goods_listing_shop_sku", columnNames = ["shop_code", "platform_sku"]),
    ],
)
class LocalGoodsListing : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "platform_sku", nullable = false, length = 255)
    var platformSku: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "related_sku_code", length = 128)
    var relatedSkuCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_status", nullable = false, length = 32)
    var salesStatus: SalesStatus = SalesStatus.DRAFT
}
