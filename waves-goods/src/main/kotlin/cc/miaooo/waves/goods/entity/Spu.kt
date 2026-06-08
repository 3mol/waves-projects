package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity

class Spu : BaseEntity() {

    var spuCode: String = ""

    var name: String = ""

    var description: String = ""

    var categoryCode: String = ""

    var brand: String = ""

    var images: String = ""

    var status: Int = 1

    var attributeGroupCodes: MutableList<String> = mutableListOf()

    var extraAttributeCodes: MutableList<String> = mutableListOf()

}
