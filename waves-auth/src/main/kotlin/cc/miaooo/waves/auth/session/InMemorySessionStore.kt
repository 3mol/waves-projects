package cc.miaooo.waves.auth.session

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

@Component
@ConditionalOnProperty(name = ["waves.auth.session.store"], havingValue = "in-memory", matchIfMissing = true)
class InMemorySessionStore(
    private val properties: AuthSessionProperties,
    private val clock: Clock = Clock.systemUTC(),
) : SessionStore {

    private data class SessionEntry(
        val record: SessionRecord,
        val expiresAtMillis: Long,
    )

    private data class AuthzEntry(
        val snapshot: UserAuthzSnapshot,
        val expiresAtMillis: Long,
    )

    private data class FailEntry(
        val count: Int,
        val expiresAtMillis: Long,
    )

    private val sessions = ConcurrentHashMap<String, SessionEntry>()
    private val userSessions = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val userAuthz = ConcurrentHashMap<String, AuthzEntry>()
    private val loginFails = ConcurrentHashMap<String, FailEntry>()

    override fun createSession(tokenHash: String, record: SessionRecord) {
        val now = clock.millis()
        val exp = minOf(now + properties.ttlSeconds * 1_000L, record.maxExpireAt)
        sessions[tokenHash] = SessionEntry(record, exp)
        userSessions.computeIfAbsent(record.userCode) { ConcurrentHashMap() }[record.sessionId] = tokenHash
    }

    override fun findSession(tokenHash: String): SessionRecord? {
        val entry = sessions[tokenHash] ?: return null
        val now = clock.millis()
        if (now >= entry.expiresAtMillis || now >= entry.record.maxExpireAt) {
            deleteSession(tokenHash)
            return null
        }
        return entry.record
    }

    override fun touchSession(tokenHash: String, updated: SessionRecord) {
        val now = clock.millis()
        if (now >= updated.maxExpireAt) {
            deleteSession(tokenHash)
            return
        }
        val exp = minOf(now + properties.ttlSeconds * 1_000L, updated.maxExpireAt)
        sessions[tokenHash] = SessionEntry(updated, exp)
    }

    override fun deleteSession(tokenHash: String) {
        val removed = sessions.remove(tokenHash)?.record ?: return
        userSessions[removed.userCode]?.remove(removed.sessionId)
    }

    override fun listUserSessions(userCode: String): List<SessionRecord> {
        val map = userSessions[userCode] ?: return emptyList()
        val now = clock.millis()
        val active = mutableListOf<SessionRecord>()
        val staleSessionIds = mutableListOf<String>()
        map.forEach { (sid, tokenHash) ->
            val entry = sessions[tokenHash]
            if (entry == null || now >= entry.expiresAtMillis || now >= entry.record.maxExpireAt) {
                sessions.remove(tokenHash)
                staleSessionIds.add(sid)
            } else {
                active.add(entry.record)
            }
        }
        staleSessionIds.forEach { map.remove(it) }
        return active.sortedByDescending { it.loginAt }
    }

    override fun kickSession(userCode: String, sessionId: String): Boolean {
        val map = userSessions[userCode] ?: return false
        val tokenHash = map.remove(sessionId) ?: return false
        sessions.remove(tokenHash)
        return true
    }

    override fun kickAllSessions(userCode: String): Int {
        val map = userSessions.remove(userCode)
        var kicked = 0
        map?.values?.forEach { tokenHash ->
            if (sessions.remove(tokenHash) != null) kicked++
        }
        userAuthz.remove(userCode)
        return kicked
    }

    override fun saveUserAuthz(snapshot: UserAuthzSnapshot) {
        val exp = clock.millis() + properties.authzCacheTtlSeconds * 1_000L
        userAuthz[snapshot.userCode] = AuthzEntry(snapshot, exp)
    }

    override fun getUserAuthz(userCode: String): UserAuthzSnapshot? {
        val entry = userAuthz[userCode] ?: return null
        if (clock.millis() >= entry.expiresAtMillis) {
            userAuthz.remove(userCode)
            return null
        }
        return entry.snapshot
    }

    override fun evictUserAuthz(userCode: String) {
        userAuthz.remove(userCode)
    }

    override fun evictUsersAuthz(userCodes: Collection<String>) {
        userCodes.forEach { userAuthz.remove(it) }
    }

    override fun isLoginLocked(username: String): Boolean {
        val entry = loginFails[username] ?: return false
        if (clock.millis() >= entry.expiresAtMillis) {
            loginFails.remove(username)
            return false
        }
        return entry.count >= properties.loginFailMaxAttempts
    }

    override fun recordLoginFailure(username: String): Int {
        val now = clock.millis()
        val exp = now + properties.loginFailLockSeconds * 1_000L
        val updated = loginFails.compute(username) { _, prev ->
            if (prev == null || now >= prev.expiresAtMillis) {
                FailEntry(1, exp)
            } else {
                FailEntry(prev.count + 1, exp)
            }
        }!!
        return updated.count
    }

    override fun clearLoginFailure(username: String) {
        loginFails.remove(username)
    }
}
