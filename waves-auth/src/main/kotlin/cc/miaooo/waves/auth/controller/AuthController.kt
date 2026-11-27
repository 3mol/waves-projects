package cc.miaooo.waves.auth.controller

import cc.miaooo.waves.auth.dto.AuthUserDto
import cc.miaooo.waves.auth.dto.ChangePasswordRequest
import cc.miaooo.waves.auth.dto.LoginRequest
import cc.miaooo.waves.auth.dto.LoginResponse
import cc.miaooo.waves.auth.service.AuthService
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthenticatedOnly
import cc.miaooo.waves.common.security.PublicEndpoint
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val authService: AuthService,
    private val sessionProperties: AuthSessionProperties,
) {

    @PublicEndpoint
    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse,
    ): ResponseDto<LoginResponse> {
        val ip = httpRequest.getHeader("X-Forwarded-For")?.substringBefore(',')?.trim()
            ?: httpRequest.remoteAddr
        val userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT)
        val result = authService.login(request, ip, userAgent)
        writeSessionCookie(httpResponse, result.token, sessionProperties.maxLifetimeSeconds)
        return ResponseDto.success(result)
    }

    @PublicEndpoint
    @PostMapping("/logout")
    fun logout(httpRequest: HttpServletRequest, httpResponse: HttpServletResponse): ResponseDto<Unit> {
        val rawToken = extractToken(httpRequest)
        authService.logout(rawToken)
        clearSessionCookie(httpResponse)
        return ResponseDto.success()
    }

    @AuthenticatedOnly
    @GetMapping("/me")
    fun me(): ResponseDto<AuthUserDto> {
        val principal = AuthContextHolder.requireUser()
        return ResponseDto.success(authService.me(principal))
    }

    @AuthenticatedOnly
    @PutMapping("/password")
    fun changePassword(
        @Valid @RequestBody request: ChangePasswordRequest,
        httpResponse: HttpServletResponse,
    ): ResponseDto<Unit> {
        val principal = AuthContextHolder.requireUser()
        authService.changePassword(principal, request)
        clearSessionCookie(httpResponse)
        return ResponseDto.success()
    }

    private fun extractToken(request: HttpServletRequest): String? {
        val authHeader = request.getHeader(HttpHeaders.AUTHORIZATION)
        if (!authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return authHeader.substring(7).trim().takeIf { it.isNotEmpty() }
        }
        return request.cookies?.firstOrNull { it.name == AuthHeaders.COOKIE_SESSION }?.value
            ?.takeIf { it.isNotBlank() }
    }

    private fun writeSessionCookie(response: HttpServletResponse, token: String, maxAgeSeconds: Long) {
        val cookie = ResponseCookie.from(AuthHeaders.COOKIE_SESSION, token)
            .httpOnly(true)
            .secure(sessionProperties.cookieSecure)
            .sameSite("Lax")
            .path("/api")
            .maxAge(maxAgeSeconds)
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    private fun clearSessionCookie(response: HttpServletResponse) {
        val cookie = ResponseCookie.from(AuthHeaders.COOKIE_SESSION, "")
            .httpOnly(true)
            .secure(sessionProperties.cookieSecure)
            .sameSite("Lax")
            .path("/api")
            .maxAge(0)
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }
}
