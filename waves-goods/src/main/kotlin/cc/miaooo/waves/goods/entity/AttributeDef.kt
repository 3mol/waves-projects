package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.AttributeValueType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "attribute_def",
    uniqueConstraints = [UniqueConstraint(columnNames = ["code"])],
)
class AttributeDef : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "value_type", nullable = false)
    var valueType: AttributeValueType = AttributeValueType.TEXT

    @Column(nullable = false)
    var unit: String = ""

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "attribute_def_option",
        joinColumns = [JoinColumn(name = "attribute_def_id")],
    )
    @Column(name = "option_value")
    @OrderBy
    var options: MutableList<String> = mutableListOf()

}
