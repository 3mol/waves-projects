package cc.miaooo.waves.auth.session

object SessionRedisKeys {
    fun sessionKey(tokenHash: String): String = "waves:auth:session:$tokenHash"
    fun userSessionsKey(userCode: String): String = "waves:auth:user-sessions:$userCode"
    fun userAuthzKey(userCode: String): String = "waves:auth:user-authz:$userCode"
    fun loginFailKey(username: String): String = "waves:auth:login-fail:$username"
}

interface SessionStore {
    fun createSession(tokenHash: String, record: SessionRecord)
    fun findSession(tokenHash: String): SessionRecord?
    fun touchSession(tokenHash: String, updated: SessionRecord)
    fun deleteSession(tokenHash: String)
    fun listUserSessions(userCode: String): List<SessionRecord>
    fun kickSession(userCode: String, sessionId: String): Boolean
    fun kickAllSessions(userCode: String): Int

    fun saveUserAuthz(snapshot: UserAuthzSnapshot)
    fun getUserAuthz(userCode: String): UserAuthzSnapshot?
    fun evictUserAuthz(userCode: String)
    fun evictUsersAuthz(userCodes: Collection<String>)

    fun isLoginLocked(username: String): Boolean
    fun recordLoginFailure(username: String): Int
    fun clearLoginFailure(username: String)
}
