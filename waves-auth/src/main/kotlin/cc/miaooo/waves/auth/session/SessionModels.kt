package cc.miaooo.waves.auth.session

import cc.miaooo.waves.auth.enum.UserStatus

data class SessionRecord(
    val sessionId: String,
    val userCode: String,
    val username: String,
    val displayName: String,
    val loginAt: Long,
    val lastActiveAt: Long,
    val maxExpireAt: Long,
    val ip: String? = null,
    val userAgent: String? = null,
)

data class UserAuthzSnapshot(
    val userCode: String,
    val status: UserStatus,
    val roles: Set<String>,
    val permissions: Set<String>,
)
