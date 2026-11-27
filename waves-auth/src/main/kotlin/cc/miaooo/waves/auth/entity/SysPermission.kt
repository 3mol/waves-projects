package cc.miaooo.waves.auth.entity

import cc.miaooo.waves.auth.enum.PermissionStatus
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
    name = "sys_permission",
    indexes = [
        Index(name = "uk_sys_perm_code", columnList = "perm_code", unique = true),
        Index(name = "idx_sys_perm_domain", columnList = "domain"),
    ],
)
class SysPermission : BaseEntity() {

    @Column(name = "perm_code", nullable = false, length = 128, unique = true)
    var permCode: String = ""

    @Column(name = "display_name", nullable = false, length = 128)
    var displayName: String = ""

    @Column(name = "domain", nullable = false, length = 64)
    var domain: String = ""

    @Column(name = "perm_group", nullable = false, length = 64)
    var permGroup: String = ""

    @Column(name = "source_service", nullable = false, length = 64)
    var sourceService: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: PermissionStatus = PermissionStatus.ACTIVE

    @Column(name = "last_reported_at", nullable = false)
    var lastReportedAt: LocalDateTime = LocalDateTime.now()

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
