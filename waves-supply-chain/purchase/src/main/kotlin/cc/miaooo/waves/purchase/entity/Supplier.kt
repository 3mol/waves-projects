package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "supplier",
    uniqueConstraints = [UniqueConstraint(columnNames = ["code"])],
)
class Supplier : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Column(name = "contact_name")
    var contactName: String = ""

    @Column(name = "contact_phone")
    var contactPhone: String = ""

    @Column(nullable = false)
    var address: String = ""

    @Column(nullable = false)
    var status: Int = 1
}
