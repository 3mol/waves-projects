package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table

@Entity
@Table(
    name = "category",
    uniqueConstraints = [jakarta.persistence.UniqueConstraint(columnNames = ["code"])],
)
class Category : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(nullable = false)
    var name: String = ""

}
