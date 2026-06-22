package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity

class Supplier : BaseEntity() {

    var code: String = ""

    var name: String = ""

    var contactName: String = ""

    var contactPhone: String = ""

    var address: String = ""

    var status: Int = 1
}
