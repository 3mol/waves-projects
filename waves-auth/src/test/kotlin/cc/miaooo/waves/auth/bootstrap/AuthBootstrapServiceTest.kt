package cc.miaooo.waves.auth.bootstrap

import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.enum.PermissionStatus
import cc.miaooo.waves.auth.repository.InMemoryPermissionRepository
import cc.miaooo.waves.auth.repository.InMemoryRolePermissionRepository
import cc.miaooo.waves.auth.repository.InMemoryRoleRepository
import cc.miaooo.waves.auth.repository.InMemoryUserRepository
import cc.miaooo.waves.auth.repository.InMemoryUserRoleRepository
import cc.miaooo.waves.auth.service.IamService
import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.auth.session.InMemorySessionStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

class AuthBootstrapServiceTest {

    @Test
    fun initializerRunsBeforeWebServerViaSmartInitializingSingleton() {
        assertTrue(SmartInitializingSingleton::class.java.isAssignableFrom(AuthBootstrapInitializer::class.java))
    }

    @Test
    fun newlyCreatedOperatorAndViewerBackfillPreExistingBusinessPermissionsWithoutOverwritingLaterEdits() {
        val userRepo = InMemoryUserRepository()
        val roleRepo = InMemoryRoleRepository()
        val userRoleRepo = InMemoryUserRoleRepository()
        val permRepo = InMemoryPermissionRepository()
        val rolePermRepo = InMemoryRolePermissionRepository()
        val sessionStore = InMemorySessionStore(AuthSessionProperties())
        val encoder = BCryptPasswordEncoder()
        val iamService = IamService(userRepo, roleRepo, permRepo, userRoleRepo, rolePermRepo, sessionStore, encoder)
        val bootstrapService = AuthBootstrapService(
            userRepo,
            roleRepo,
            userRoleRepo,
            permRepo,
            rolePermRepo,
            iamService,
            encoder,
            AuthBootstrapProperties(),
        )

        // 模拟业务服务权限先于 bootstrap 入库
        val readPerm = permRepo.save(
            SysPermission().apply {
                permCode = "goods:item:read"
                displayName = "查看商品"
                domain = "goods"
                permGroup = "商品"
                sourceService = "waves-goods"
                status = PermissionStatus.ACTIVE
            },
        )
        val writePerm = permRepo.save(
            SysPermission().apply {
                permCode = "goods:item:write"
                displayName = "管理商品"
                domain = "goods"
                permGroup = "商品"
                sourceService = "waves-goods"
                status = PermissionStatus.ACTIVE
            },
        )

        bootstrapService.initializeDefaults()

        val operatorRole = roleRepo.findByRoleCode("OPERATOR")!!
        val viewerRole = roleRepo.findByRoleCode("VIEWER")!!
        val operatorPermIds = rolePermRepo.findByRoleId(operatorRole.id!!).map { it.permissionId }.toSet()
        val viewerPermIds = rolePermRepo.findByRoleId(viewerRole.id!!).map { it.permissionId }.toSet()

        assertTrue(readPerm.id!! in operatorPermIds)
        assertTrue(writePerm.id!! in operatorPermIds)
        assertTrue(readPerm.id!! in viewerPermIds)
        assertTrue(writePerm.id!! !in viewerPermIds)

        // 模拟管理员手工回收 VIEWER 权限后再次重启，不应被回填覆盖
        rolePermRepo.replaceForRole(viewerRole.id!!, emptyList())
        bootstrapService.initializeDefaults()
        assertEquals(emptyList<Long>(), rolePermRepo.findByRoleId(viewerRole.id!!).map { it.permissionId })
    }
}
