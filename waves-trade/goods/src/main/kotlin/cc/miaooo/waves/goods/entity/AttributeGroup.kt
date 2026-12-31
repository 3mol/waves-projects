package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "attribute_group",
    uniqueConstraints = [UniqueConstraint(columnNames = ["group_code"])],
)
class AttributeGroup : BaseEntity() {

    @Column(name = "group_code", nullable = false)
    var groupCode: String = ""

    @Column(nullable = false)
    var name: String = ""

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "attribute_group_item",
        joinColumns = [JoinColumn(name = "attribute_group_id")],
    )
    @OrderBy
    var items: MutableList<AttributeGroupItem> = mutableListOf()

}

@Embeddable
data class AttributeGroupItem(
    @Column(name = "attribute_code", nullable = false)
    var attributeCode: String,
    @Column(name = "is_required", nullable = false)
    var required: Boolean = false,
)
