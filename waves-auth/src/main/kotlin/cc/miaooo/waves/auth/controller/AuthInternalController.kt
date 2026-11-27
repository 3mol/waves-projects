package cc.miaooo.waves.auth.controller

import cc.miaooo.waves.auth.dto.IntrospectRequest
import cc.miaooo.waves.auth.dto.IntrospectResponse
import cc.miaooo.waves.auth.dto.UserAuthzResponse
import cc.miaooo.waves.auth.service.AuthService
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth/internal")
class AuthInternalController(
    private val authService: AuthService,
) {

    @PostMapping("/introspect")
    fun introspect(@RequestBody request: IntrospectRequest): ResponseDto<IntrospectResponse> =
        ResponseDto.success(authService.introspect(request.token))

    @GetMapping("/user-authz/{userCode}")
    fun userAuthz(@PathVariable userCode: String): ResponseDto<UserAuthzResponse> {
        val resp = authService.getUserAuthz(userCode)
            ?: throw BusinessException(BusinessException.IAM_USER_NOT_FOUND, "用户不存在: $userCode")
        return ResponseDto.success(resp)
    }
}
