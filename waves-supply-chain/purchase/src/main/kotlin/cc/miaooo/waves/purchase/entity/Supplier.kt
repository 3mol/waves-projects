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

    @Column(name = "source_platform", nullable = false, length = 32)
    var sourcePlatform: String = ""

    @Column(name = "external_member_id", nullable = false, length = 128)
    var externalMemberId: String = ""

    @Column(name = "shop_url", nullable = false, columnDefinition = "text")
    var shopUrl: String = ""
}
