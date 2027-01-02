package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.SkuType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

@Entity
@Table(
    name = "sku",
    uniqueConstraints = [UniqueConstraint(columnNames = ["sku_code"])],
)
class Sku : BaseEntity() {

    @Column(name = "spu_code", nullable = false)
    var spuCode: String = ""

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var type: SkuType = SkuType.SINGLE

    @Column(nullable = false, precision = 19, scale = 4)
    var price: BigDecimal = BigDecimal.ZERO

    @Column(nullable = false)
    var status: Int = 1

    @Column(name = "images", nullable = false, columnDefinition = "text")
    var images: String = ""

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "sku_attribute",
        joinColumns = [JoinColumn(name = "sku_id")],
    )
    @OrderBy("code")
    var attributes: MutableList<AttributeTriple> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "sku_bundle_component",
        joinColumns = [JoinColumn(name = "sku_id")],
    )
    var bundleComponents: MutableList<BundleComponent> = mutableListOf()

}

@Embeddable
data class AttributeTriple(
    @Column(name = "code", nullable = false)
    var code: String,
    @Column(name = "name", nullable = false)
    var name: String,
    @Column(name = "value")
    var value: String = "",
    @Column(name = "unit")
    var unit: String = "",
    @Enumerated(EnumType.STRING)
    @Column(name = "value_type", nullable = false)
    var valueType: AttributeValueType = AttributeValueType.TEXT,
)

@Embeddable
data class BundleComponent(
    @Column(name = "component_sku_id", nullable = false)
    var componentSkuId: Long,
    @Column(name = "quantity", nullable = false)
    var quantity: Int,
)
