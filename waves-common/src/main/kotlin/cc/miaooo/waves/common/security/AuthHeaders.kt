package cc.miaooo.waves.common.security

object AuthHeaders {
    const val HEADER_AUTH_CONTEXT = "X-Waves-Auth-Context"
    const val HEADER_INTERNAL_TOKEN = "X-Waves-Internal-Token"
    const val HEADER_REQUESTED_WITH = "X-Requested-With"
    const val REQUESTED_WITH_UI_VALUE = "WavesUI"
    const val COOKIE_SESSION = "WAVES_SESSION"
    const val WILDCARD_PERMISSION = "*"
    const val ROLE_ADMIN = "ADMIN"
}
