package cc.miaooo.waves.auth.controller

import cc.miaooo.waves.auth.dto.CreateRoleRequest
import cc.miaooo.waves.auth.dto.CreateUserRequest
import cc.miaooo.waves.auth.dto.PermissionDomainDto
import cc.miaooo.waves.auth.dto.ResetPasswordRequest
import cc.miaooo.waves.auth.dto.RoleDto
import cc.miaooo.waves.auth.dto.SessionInfoDto
import cc.miaooo.waves.auth.dto.UpdateRolePermissionsRequest
import cc.miaooo.waves.auth.dto.UpdateRoleRequest
import cc.miaooo.waves.auth.dto.UpdateUserRequest
import cc.miaooo.waves.auth.dto.UpdateUserRolesRequest
import cc.miaooo.waves.auth.dto.UpdateUserStatusRequest
import cc.miaooo.waves.auth.dto.UserSummaryDto
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.security.IamPermission
import cc.miaooo.waves.auth.security.RequirePermission
import cc.miaooo.waves.auth.service.IamService
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthContextHolder
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/iam")
class IamController(
    private val iamService: IamService,
) {

    @RequirePermission(IamPermission.USER_READ)
    @GetMapping("/users")
    fun listUsers(
        @RequestParam(required = false) keyword: String?,
        @RequestParam(required = false) status: UserStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<UserSummaryDto>> =
        ResponseDto.success(iamService.listUsers(keyword, status, page, size))

    @RequirePermission(IamPermission.USER_WRITE)
    @PostMapping("/users")
    fun createUser(@Valid @RequestBody request: CreateUserRequest): ResponseDto<UserSummaryDto> =
        ResponseDto.success(iamService.createUser(request))

    @RequirePermission(IamPermission.USER_WRITE)
    @PutMapping("/users/{userCode}")
    fun updateUser(
        @PathVariable userCode: String,
        @Valid @RequestBody request: UpdateUserRequest,
    ): ResponseDto<UserSummaryDto> =
        ResponseDto.success(iamService.updateUser(userCode, request))

    @RequirePermission(IamPermission.USER_WRITE)
    @PutMapping("/users/{userCode}/status")
    fun updateUserStatus(
        @PathVariable userCode: String,
        @RequestBody request: UpdateUserStatusRequest,
    ): ResponseDto<UserSummaryDto> {
        val operator = AuthContextHolder.requireUser()
        return ResponseDto.success(iamService.updateUserStatus(userCode, request, operator.userCode))
    }

    @RequirePermission(IamPermission.USER_WRITE)
    @PutMapping("/users/{userCode}/reset-password")
    fun resetPassword(
        @PathVariable userCode: String,
        @Valid @RequestBody request: ResetPasswordRequest,
    ): ResponseDto<Unit> {
        iamService.resetPassword(userCode, request)
        return ResponseDto.success()
    }

    @RequirePermission(IamPermission.USER_WRITE)
    @PutMapping("/users/{userCode}/roles")
    fun updateUserRoles(
        @PathVariable userCode: String,
        @RequestBody request: UpdateUserRolesRequest,
    ): ResponseDto<UserSummaryDto> =
        ResponseDto.success(iamService.updateUserRoles(userCode, request))

    @RequirePermission(IamPermission.USER_WRITE)
    @DeleteMapping("/users/{userCode}/login-lock")
    fun unlockLogin(@PathVariable userCode: String): ResponseDto<Unit> {
        iamService.unlockLogin(userCode)
        return ResponseDto.success()
    }

    @RequirePermission(IamPermission.SESSION_KICK)
    @GetMapping("/users/{userCode}/sessions")
    fun listUserSessions(@PathVariable userCode: String): ResponseDto<List<SessionInfoDto>> {
        val operator = AuthContextHolder.requireUser()
        return ResponseDto.success(iamService.listUserSessions(userCode, operator.sessionId))
    }

    @RequirePermission(IamPermission.SESSION_KICK)
    @DeleteMapping("/users/{userCode}/sessions/{sessionId}")
    fun kickSession(
        @PathVariable userCode: String,
        @PathVariable sessionId: String,
    ): ResponseDto<Unit> {
        val operator = AuthContextHolder.requireUser()
        iamService.kickSession(userCode, sessionId, operator.userCode, operator.sessionId)
        return ResponseDto.success()
    }

    @RequirePermission(IamPermission.SESSION_KICK)
    @DeleteMapping("/users/{userCode}/sessions")
    fun kickAllSessions(@PathVariable userCode: String): ResponseDto<Unit> {
        val operator = AuthContextHolder.requireUser()
        iamService.kickAllSessions(userCode, operator.userCode)
        return ResponseDto.success()
    }

    @RequirePermission(IamPermission.ROLE_READ)
    @GetMapping("/roles")
    fun listRoles(): ResponseDto<List<RoleDto>> =
        ResponseDto.success(iamService.listRoles())

    @RequirePermission(IamPermission.ROLE_WRITE)
    @PostMapping("/roles")
    fun createRole(@Valid @RequestBody request: CreateRoleRequest): ResponseDto<RoleDto> =
        ResponseDto.success(iamService.createRole(request))

    @RequirePermission(IamPermission.ROLE_WRITE)
    @PutMapping("/roles/{roleCode}")
    fun updateRole(
        @PathVariable roleCode: String,
        @Valid @RequestBody request: UpdateRoleRequest,
    ): ResponseDto<RoleDto> =
        ResponseDto.success(iamService.updateRole(roleCode, request))

    @RequirePermission(IamPermission.ROLE_WRITE)
    @DeleteMapping("/roles/{roleCode}")
    fun deleteRole(@PathVariable roleCode: String): ResponseDto<Unit> {
        iamService.deleteRole(roleCode)
        return ResponseDto.success()
    }

    @RequirePermission(IamPermission.ROLE_WRITE)
    @PutMapping("/roles/{roleCode}/permissions")
    fun updateRolePermissions(
        @PathVariable roleCode: String,
        @RequestBody request: UpdateRolePermissionsRequest,
    ): ResponseDto<RoleDto> =
        ResponseDto.success(iamService.updateRolePermissions(roleCode, request))

    @RequirePermission(IamPermission.ROLE_READ)
    @GetMapping("/permissions")
    fun listPermissions(): ResponseDto<List<PermissionDomainDto>> =
        ResponseDto.success(iamService.listPermissionsTree())
}
