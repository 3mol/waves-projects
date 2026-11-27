package cc.miaooo.waves.auth.entity

import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.LocalDateTime

@Entity
@Table(
    name = "sys_user",
    indexes = [
        Index(name = "uk_sys_user_code", columnList = "user_code", unique = true),
        Index(name = "uk_sys_user_username", columnList = "username", unique = true),
    ],
)
class SysUser : BaseEntity() {

    @Column(name = "user_code", nullable = false, length = 64, unique = true)
    var userCode: String = ""

    @Column(name = "username", nullable = false, length = 64, unique = true)
    var username: String = ""

    @Column(name = "display_name", nullable = false, length = 128)
    var displayName: String = ""

    @Column(name = "password_hash", nullable = false, length = 255)
    var passwordHash: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: UserStatus = UserStatus.ACTIVE

    @Column(name = "last_login_at")
    var lastLoginAt: LocalDateTime? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
