package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.SkuType
import java.math.BigDecimal

class Sku : BaseEntity() {

    var spuCode: String = ""

    var skuCode: String = ""

    var name: String = ""

    var type: SkuType = SkuType.SINGLE

    var price: BigDecimal = BigDecimal.ZERO

    var status: Int = 1

    var attributes: MutableList<AttributeTriple> = mutableListOf()

    var bundleComponents: MutableList<BundleComponent> = mutableListOf()

}

data class AttributeTriple(
    var code: String,
    var name: String,
    var value: String = "",
    var unit: String = "",
    var valueType: AttributeValueType = AttributeValueType.TEXT
)

data class BundleComponent(
    var componentSkuId: Long,
    var quantity: Int
)
