package cc.miaooo.waves.base.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "dict_item",
    uniqueConstraints = [UniqueConstraint(name = "uk_dict_item_type_code", columnNames = ["dict_type_code", "item_code"])],
)
class DictItem : BaseEntity() {

    @Column(name = "dict_type_code", nullable = false, length = 64)
    var dictTypeCode: String = ""

    @Column(name = "item_code", nullable = false, length = 64)
    var itemCode: String = ""

    @Column(name = "item_label", nullable = false, length = 128)
    var itemLabel: String = ""

    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int = 0

    @Column(name = "extra_json", columnDefinition = "TEXT")
    var extraJson: String? = null

    @Column(name = "status", nullable = false)
    var status: Int = 1
}
