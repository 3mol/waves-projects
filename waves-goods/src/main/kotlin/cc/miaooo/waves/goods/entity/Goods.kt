package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesStatus

class Goods : BaseEntity() {

    var platformSku: String = ""

    var relatedSkuCode: String? = null

    var salesId: String = ""

    var name: String = ""

    var salesStatus: SalesStatus = SalesStatus.DRAFT

    var salesPlatform: String = ""

    var productAttributeGroupCodes: MutableList<String> = mutableListOf()

    var extraProductAttributeCodes: MutableList<String> = mutableListOf()

    var productAttributes: MutableList<AttributeTriple> = mutableListOf()

    var platformAttributeGroupCodes: MutableList<String> = mutableListOf()

    var extraPlatformAttributeCodes: MutableList<String> = mutableListOf()

    var platformAttributes: MutableList<AttributeTriple> = mutableListOf()

}
