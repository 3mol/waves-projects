package cc.miaooo.waves.auth.repository.jpa

import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysRolePermission
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.entity.SysUserRole
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.PermissionRepository
import cc.miaooo.waves.auth.repository.RolePermissionRepository
import cc.miaooo.waves.auth.repository.RoleRepository
import cc.miaooo.waves.auth.repository.UserRepository
import cc.miaooo.waves.auth.repository.UserRoleRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaUserRepositoryInner : JpaRepository<SysUser, Long> {
    fun findByUserCode(userCode: String): SysUser?
    fun findByUsername(username: String): SysUser?
    fun existsByUserCode(userCode: String): Boolean
    fun existsByUsername(username: String): Boolean

    @Query(
        """
        SELECT u FROM SysUser u
        WHERE (:status IS NULL OR u.status = :status)
          AND (
            :kw IS NULL OR :kw = '' OR
            LOWER(u.username) LIKE LOWER(CONCAT('%', :kw, '%')) OR
            LOWER(u.displayName) LIKE LOWER(CONCAT('%', :kw, '%')) OR
            LOWER(u.userCode) LIKE LOWER(CONCAT('%', :kw, '%'))
          )
        ORDER BY u.id ASC
        """,
    )
    fun search(
        @Param("kw") keyword: String?,
        @Param("status") status: UserStatus?,
        pageable: Pageable,
    ): Page<SysUser>
}

@Repository
@Profile("db")
class JpaUserRepositoryAdapter(
    private val inner: JpaUserRepositoryInner,
) : UserRepository {
    override fun save(entity: SysUser): SysUser = inner.save(entity)
    override fun findById(id: Long): SysUser? = inner.findById(id).orElse(null)
    override fun findAll(): List<SysUser> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SysUser> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByUserCode(userCode: String): SysUser? = inner.findByUserCode(userCode)
    override fun findByUsername(username: String): SysUser? = inner.findByUsername(username)
    override fun existsByUserCode(userCode: String): Boolean = inner.existsByUserCode(userCode)
    override fun existsByUsername(username: String): Boolean = inner.existsByUsername(username)
    override fun findAllByIds(ids: Collection<Long>): List<SysUser> =
        if (ids.isEmpty()) emptyList() else inner.findAllById(ids)
    override fun search(keyword: String?, status: UserStatus?, pageable: Pageable): Page<SysUser> =
        inner.search(keyword?.trim(), status, pageable)
}

interface JpaRoleRepositoryInner : JpaRepository<SysRole, Long> {
    fun findByRoleCode(roleCode: String): SysRole?
    fun existsByRoleCode(roleCode: String): Boolean
    fun findByRoleCodeIn(roleCodes: Collection<String>): List<SysRole>
}

@Repository
@Profile("db")
class JpaRoleRepositoryAdapter(
    private val inner: JpaRoleRepositoryInner,
) : RoleRepository {
    override fun save(entity: SysRole): SysRole = inner.save(entity)
    override fun findById(id: Long): SysRole? = inner.findById(id).orElse(null)
    override fun findAll(): List<SysRole> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SysRole> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByRoleCode(roleCode: String): SysRole? = inner.findByRoleCode(roleCode)
    override fun existsByRoleCode(roleCode: String): Boolean = inner.existsByRoleCode(roleCode)
    override fun findByRoleCodes(roleCodes: Collection<String>): List<SysRole> =
        if (roleCodes.isEmpty()) emptyList() else inner.findByRoleCodeIn(roleCodes)
    override fun findAllByIds(ids: Collection<Long>): List<SysRole> =
        if (ids.isEmpty()) emptyList() else inner.findAllById(ids)
}

interface JpaPermissionRepositoryInner : JpaRepository<SysPermission, Long> {
    fun findByPermCode(permCode: String): SysPermission?
    fun findByPermCodeIn(permCodes: Collection<String>): List<SysPermission>
}

@Repository
@Profile("db")
class JpaPermissionRepositoryAdapter(
    private val inner: JpaPermissionRepositoryInner,
) : PermissionRepository {
    override fun save(entity: SysPermission): SysPermission = inner.save(entity)
    override fun findById(id: Long): SysPermission? = inner.findById(id).orElse(null)
    override fun findAll(): List<SysPermission> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SysPermission> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByPermCode(permCode: String): SysPermission? = inner.findByPermCode(permCode)
    override fun findByPermCodes(permCodes: Collection<String>): List<SysPermission> =
        if (permCodes.isEmpty()) emptyList() else inner.findByPermCodeIn(permCodes)
    override fun findAllByIds(ids: Collection<Long>): List<SysPermission> =
        if (ids.isEmpty()) emptyList() else inner.findAllById(ids)
}

interface JpaUserRoleRepositoryInner : JpaRepository<SysUserRole, Long> {
    fun findByUserId(userId: Long): List<SysUserRole>
    fun findByRoleId(roleId: Long): List<SysUserRole>
    fun findByUserIdIn(userIds: Collection<Long>): List<SysUserRole>
    fun existsByRoleId(roleId: Long): Boolean
    fun existsByUserIdAndRoleId(userId: Long, roleId: Long): Boolean
    fun deleteByUserId(userId: Long)
}

@Repository
@Profile("db")
class JpaUserRoleRepositoryAdapter(
    private val inner: JpaUserRoleRepositoryInner,
) : UserRoleRepository {
    override fun findByUserId(userId: Long): List<SysUserRole> = inner.findByUserId(userId)
    override fun findByRoleId(roleId: Long): List<SysUserRole> = inner.findByRoleId(roleId)
    override fun findByUserIds(userIds: Collection<Long>): List<SysUserRole> =
        if (userIds.isEmpty()) emptyList() else inner.findByUserIdIn(userIds)
    override fun existsByRoleId(roleId: Long): Boolean = inner.existsByRoleId(roleId)

    override fun addLinkIfAbsent(userId: Long, roleId: Long) {
        if (!inner.existsByUserIdAndRoleId(userId, roleId)) {
            inner.save(
                SysUserRole().apply {
                    this.userId = userId
                    this.roleId = roleId
                },
            )
        }
    }

    override fun replaceForUser(userId: Long, roleIds: Collection<Long>) {
        inner.deleteByUserId(userId)
        inner.flush()
        val entries = roleIds.distinct().map { rid ->
            SysUserRole().apply {
                this.userId = userId
                this.roleId = rid
            }
        }
        if (entries.isNotEmpty()) {
            inner.saveAll(entries)
        }
    }
}

interface JpaRolePermissionRepositoryInner : JpaRepository<SysRolePermission, Long> {
    fun findByRoleId(roleId: Long): List<SysRolePermission>
    fun findByRoleIdIn(roleIds: Collection<Long>): List<SysRolePermission>
    fun existsByRoleIdAndPermissionId(roleId: Long, permissionId: Long): Boolean
    fun deleteByRoleId(roleId: Long)
}

@Repository
@Profile("db")
class JpaRolePermissionRepositoryAdapter(
    private val inner: JpaRolePermissionRepositoryInner,
) : RolePermissionRepository {
    override fun findByRoleId(roleId: Long): List<SysRolePermission> = inner.findByRoleId(roleId)
    override fun findByRoleIds(roleIds: Collection<Long>): List<SysRolePermission> =
        if (roleIds.isEmpty()) emptyList() else inner.findByRoleIdIn(roleIds)

    override fun addLinkIfAbsent(roleId: Long, permissionId: Long) {
        if (!inner.existsByRoleIdAndPermissionId(roleId, permissionId)) {
            inner.save(
                SysRolePermission().apply {
                    this.roleId = roleId
                    this.permissionId = permissionId
                },
            )
        }
    }

    override fun replaceForRole(roleId: Long, permissionIds: Collection<Long>) {
        inner.deleteByRoleId(roleId)
        inner.flush()
        val entries = permissionIds.distinct().map { pid ->
            SysRolePermission().apply {
                this.roleId = roleId
                this.permissionId = pid
            }
        }
        if (entries.isNotEmpty()) {
            inner.saveAll(entries)
        }
    }
}
