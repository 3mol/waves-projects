package cc.miaooo.waves.auth.repository

import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysRolePermission
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.entity.SysUserRole
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface UserRepository : Repository<SysUser, Long> {
    fun findByUserCode(userCode: String): SysUser?
    fun findByUsername(username: String): SysUser?
    fun existsByUserCode(userCode: String): Boolean
    fun existsByUsername(username: String): Boolean
    fun findAllByIds(ids: Collection<Long>): List<SysUser>
    fun search(keyword: String?, status: UserStatus?, pageable: Pageable): Page<SysUser>
}

interface RoleRepository : Repository<SysRole, Long> {
    fun findByRoleCode(roleCode: String): SysRole?
    fun existsByRoleCode(roleCode: String): Boolean
    fun findByRoleCodes(roleCodes: Collection<String>): List<SysRole>
    fun findAllByIds(ids: Collection<Long>): List<SysRole>
}

interface PermissionRepository : Repository<SysPermission, Long> {
    fun findByPermCode(permCode: String): SysPermission?
    fun findByPermCodes(permCodes: Collection<String>): List<SysPermission>
    fun findAllByIds(ids: Collection<Long>): List<SysPermission>
}

interface UserRoleRepository {
    fun findByUserId(userId: Long): List<SysUserRole>
    fun findByRoleId(roleId: Long): List<SysUserRole>
    fun findByUserIds(userIds: Collection<Long>): List<SysUserRole>
    fun existsByRoleId(roleId: Long): Boolean
    fun addLinkIfAbsent(userId: Long, roleId: Long)
    fun replaceForUser(userId: Long, roleIds: Collection<Long>)
}

interface RolePermissionRepository {
    fun findByRoleId(roleId: Long): List<SysRolePermission>
    fun findByRoleIds(roleIds: Collection<Long>): List<SysRolePermission>
    fun addLinkIfAbsent(roleId: Long, permissionId: Long)
    fun replaceForRole(roleId: Long, permissionIds: Collection<Long>)
}
