package cc.miaooo.waves.auth.entity

import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.Version

@Entity
@Table(
    name = "sys_role",
    indexes = [
        Index(name = "uk_sys_role_code", columnList = "role_code", unique = true),
    ],
)
class SysRole : BaseEntity() {

    @Column(name = "role_code", nullable = false, length = 64, unique = true)
    var roleCode: String = ""

    @Column(name = "role_name", nullable = false, length = 128)
    var roleName: String = ""

    @Column(name = "description", length = 512)
    var description: String? = null

    @Column(name = "built_in", nullable = false)
    var builtIn: Boolean = false

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: RoleStatus = RoleStatus.ACTIVE

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
