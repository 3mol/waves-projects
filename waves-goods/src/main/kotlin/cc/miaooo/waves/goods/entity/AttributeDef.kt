package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.AttributeValueType

class AttributeDef : BaseEntity() {

    var code: String = ""

    var name: String = ""

    var valueType: AttributeValueType = AttributeValueType.TEXT

    var unit: String = ""

    var options: MutableList<String> = mutableListOf()

}
