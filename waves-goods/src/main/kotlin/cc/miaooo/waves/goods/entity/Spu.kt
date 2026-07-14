package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "spu",
    uniqueConstraints = [UniqueConstraint(columnNames = ["spu_code"])],
)
class Spu : BaseEntity() {

    @Column(name = "spu_code", nullable = false)
    var spuCode: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Column(columnDefinition = "text")
    var description: String = ""

    @Column(name = "category_code", nullable = false)
    var categoryCode: String = ""

    @Column(nullable = false)
    var brand: String = ""

    @Column(columnDefinition = "text")
    var images: String = ""

    @Column(nullable = false)
    var status: Int = 1

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "spu_attribute_group_code",
        joinColumns = [JoinColumn(name = "spu_id")],
    )
    @Column(name = "group_code")
    @OrderBy
    var attributeGroupCodes: MutableList<String> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "spu_extra_attribute_code",
        joinColumns = [JoinColumn(name = "spu_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var extraAttributeCodes: MutableList<String> = mutableListOf()

}
