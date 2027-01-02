package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.math.BigDecimal

@Entity
@Table(
    name = "sku_supplier",
    uniqueConstraints = [UniqueConstraint(name = "uk_sku_supplier_sku_sup", columnNames = ["sku_code", "supplier_code"])],
)
class SkuSupplier : BaseEntity() {

    @Column(name = "sku_code", nullable = false, length = 128)
    var skuCode: String = ""

    @Column(name = "supplier_code", nullable = false, length = 128)
    var supplierCode: String = ""

    @Column(name = "source_platform", nullable = false, length = 32)
    var sourcePlatform: String = "1688"

    @Column(name = "source_offer_id", nullable = false, length = 64)
    var sourceOfferId: String = ""

    @Column(name = "source_sku_id", nullable = false, length = 128)
    var sourceSkuId: String = ""

    @Column(name = "source_url", nullable = false, columnDefinition = "text")
    var sourceUrl: String = ""

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "price_tiers_json", nullable = false, columnDefinition = "jsonb")
    var priceTiersJson: String = "[]"

    @Column(name = "min_order_quantity", nullable = false)
    var minOrderQuantity: Int = 1

    @Column(name = "lead_time_days")
    var leadTimeDays: Int? = null

    @Column(name = "shipping_fee", precision = 19, scale = 4)
    var shippingFee: BigDecimal? = null

    @Column(name = "is_default", nullable = false)
    var isDefault: Boolean = false

    @Column(name = "status", nullable = false)
    var status: Int = 1

    @Column(name = "remark", nullable = false, columnDefinition = "text")
    var remark: String = ""
}
