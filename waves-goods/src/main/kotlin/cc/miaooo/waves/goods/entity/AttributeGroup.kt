package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity

class AttributeGroup : BaseEntity() {

    var groupCode: String = ""

    var name: String = ""

    var items: MutableList<AttributeGroupItem> = mutableListOf()

}

data class AttributeGroupItem(
    var attributeCode: String,
    var required: Boolean = false
)
