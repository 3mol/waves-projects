package cc.miaooo.waves.auth.repository

import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysRolePermission
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.entity.SysUserRole
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("in-memory")
class InMemoryUserRepository : InMemoryRepository<SysUser>(), UserRepository {

    override fun findByUserCode(userCode: String): SysUser? =
        store.values.find { it.userCode == userCode }

    override fun findByUsername(username: String): SysUser? =
        store.values.find { it.username == username }

    override fun existsByUserCode(userCode: String): Boolean =
        store.values.any { it.userCode == userCode }

    override fun existsByUsername(username: String): Boolean =
        store.values.any { it.username == username }

    override fun findAllByIds(ids: Collection<Long>): List<SysUser> {
        if (ids.isEmpty()) return emptyList()
        val idSet = ids.toSet()
        return store.values.filter { it.id in idSet }
    }

    override fun search(keyword: String?, status: UserStatus?, pageable: Pageable): Page<SysUser> {
        val kw = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { user ->
                (status == null || user.status == status) &&
                    (
                        kw == null ||
                            user.username.lowercase().contains(kw) ||
                            user.displayName.lowercase().contains(kw) ||
                            user.userCode.lowercase().contains(kw)
                        )
            }
            .sortedBy { it.id ?: Long.MAX_VALUE }
        val from = pageable.offset.toInt().coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        val slice = if (from >= to) emptyList() else filtered.subList(from, to)
        return PageImpl(slice, pageable, filtered.size.toLong())
    }
}

@Repository
@Profile("in-memory")
class InMemoryRoleRepository : InMemoryRepository<SysRole>(), RoleRepository {

    override fun findByRoleCode(roleCode: String): SysRole? =
        store.values.find { it.roleCode == roleCode }

    override fun existsByRoleCode(roleCode: String): Boolean =
        store.values.any { it.roleCode == roleCode }

    override fun findByRoleCodes(roleCodes: Collection<String>): List<SysRole> {
        if (roleCodes.isEmpty()) return emptyList()
        val set = roleCodes.toSet()
        return store.values.filter { it.roleCode in set }
    }

    override fun findAllByIds(ids: Collection<Long>): List<SysRole> {
        if (ids.isEmpty()) return emptyList()
        val idSet = ids.toSet()
        return store.values.filter { it.id in idSet }
    }
}

@Repository
@Profile("in-memory")
class InMemoryPermissionRepository : InMemoryRepository<SysPermission>(), PermissionRepository {

    override fun findByPermCode(permCode: String): SysPermission? =
        store.values.find { it.permCode == permCode }

    override fun findByPermCodes(permCodes: Collection<String>): List<SysPermission> {
        if (permCodes.isEmpty()) return emptyList()
        val set = permCodes.toSet()
        return store.values.filter { it.permCode in set }
    }

    override fun findAllByIds(ids: Collection<Long>): List<SysPermission> {
        if (ids.isEmpty()) return emptyList()
        val idSet = ids.toSet()
        return store.values.filter { it.id in idSet }
    }
}

@Repository
@Profile("in-memory")
class InMemoryUserRoleRepository : UserRoleRepository {

    private val links = CopyOnWriteArrayList<SysUserRole>()
    private val idGen = AtomicLong(1)

    override fun findByUserId(userId: Long): List<SysUserRole> =
        links.filter { it.userId == userId }

    override fun findByRoleId(roleId: Long): List<SysUserRole> =
        links.filter { it.roleId == roleId }

    override fun findByUserIds(userIds: Collection<Long>): List<SysUserRole> {
        if (userIds.isEmpty()) return emptyList()
        val set = userIds.toSet()
        return links.filter { it.userId in set }
    }

    override fun existsByRoleId(roleId: Long): Boolean =
        links.any { it.roleId == roleId }

    @Synchronized
    override fun addLinkIfAbsent(userId: Long, roleId: Long) {
        if (links.none { it.userId == userId && it.roleId == roleId }) {
            links.add(
                SysUserRole().apply {
                    id = idGen.getAndIncrement()
                    this.userId = userId
                    this.roleId = roleId
                    this.createdAt = LocalDateTime.now()
                },
            )
        }
    }

    @Synchronized
    override fun replaceForUser(userId: Long, roleIds: Collection<Long>) {
        links.removeIf { it.userId == userId }
        roleIds.distinct().forEach { rid ->
            links.add(
                SysUserRole().apply {
                    id = idGen.getAndIncrement()
                    this.userId = userId
                    this.roleId = rid
                    this.createdAt = LocalDateTime.now()
                },
            )
        }
    }
}

@Repository
@Profile("in-memory")
class InMemoryRolePermissionRepository : RolePermissionRepository {

    private val links = CopyOnWriteArrayList<SysRolePermission>()
    private val idGen = AtomicLong(1)

    override fun findByRoleId(roleId: Long): List<SysRolePermission> =
        links.filter { it.roleId == roleId }

    override fun findByRoleIds(roleIds: Collection<Long>): List<SysRolePermission> {
        if (roleIds.isEmpty()) return emptyList()
        val set = roleIds.toSet()
        return links.filter { it.roleId in set }
    }

    @Synchronized
    override fun addLinkIfAbsent(roleId: Long, permissionId: Long) {
        if (links.none { it.roleId == roleId && it.permissionId == permissionId }) {
            links.add(
                SysRolePermission().apply {
                    id = idGen.getAndIncrement()
                    this.roleId = roleId
                    this.permissionId = permissionId
                    this.createdAt = LocalDateTime.now()
                },
            )
        }
    }

    @Synchronized
    override fun replaceForRole(roleId: Long, permissionIds: Collection<Long>) {
        links.removeIf { it.roleId == roleId }
        permissionIds.distinct().forEach { pid ->
            links.add(
                SysRolePermission().apply {
                    id = idGen.getAndIncrement()
                    this.roleId = roleId
                    this.permissionId = pid
                    this.createdAt = LocalDateTime.now()
                },
            )
        }
    }
}
