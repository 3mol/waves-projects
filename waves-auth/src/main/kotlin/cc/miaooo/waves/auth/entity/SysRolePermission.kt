package cc.miaooo.waves.auth.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.PrePersist
import jakarta.persistence.Table
import java.time.LocalDateTime

@Entity
@Table(
    name = "sys_role_permission",
    indexes = [
        Index(name = "uk_sys_role_perm", columnList = "role_id,permission_id", unique = true),
    ],
)
class SysRolePermission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "role_id", nullable = false)
    var roleId: Long = 0L

    @Column(name = "permission_id", nullable = false)
    var permissionId: Long = 0L

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime = LocalDateTime.now()

    @PrePersist
    fun prePersist() {
        createdAt = LocalDateTime.now()
    }
}
