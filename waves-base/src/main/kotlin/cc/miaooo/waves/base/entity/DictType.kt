package cc.miaooo.waves.base.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "dict_type",
    uniqueConstraints = [UniqueConstraint(name = "uk_dict_type_code", columnNames = ["code"])],
)
class DictType : BaseEntity() {

    @Column(name = "code", nullable = false, length = 64)
    var code: String = ""

    @Column(name = "name", nullable = false, length = 128)
    var name: String = ""

    @Column(name = "description", nullable = false, length = 255)
    var description: String = ""

    @Column(name = "built_in", nullable = false)
    var builtIn: Boolean = false

    @Column(name = "status", nullable = false)
    var status: Int = 1
}
