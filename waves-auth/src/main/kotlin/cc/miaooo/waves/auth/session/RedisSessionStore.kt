package cc.miaooo.waves.auth.session

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

@Component
@ConditionalOnProperty(name = ["waves.auth.session.store"], havingValue = "redis")
class RedisSessionStore(
    private val redisTemplate: StringRedisTemplate,
    private val objectMapper: ObjectMapper,
    private val properties: AuthSessionProperties,
    private val clock: Clock = Clock.systemUTC(),
) : SessionStore {

    override fun createSession(tokenHash: String, record: SessionRecord) {
        val now = clock.millis()
        val ttlMillis = minOf(properties.ttlSeconds * 1_000L, (record.maxExpireAt - now).coerceAtLeast(1_000L))
        val json = objectMapper.writeValueAsString(record)
        redisTemplate.opsForValue().set(SessionRedisKeys.sessionKey(tokenHash), json, Duration.ofMillis(ttlMillis))
        val userKey = SessionRedisKeys.userSessionsKey(record.userCode)
        redisTemplate.opsForHash<String, String>().put(userKey, record.sessionId, tokenHash)
        redisTemplate.expire(userKey, Duration.ofSeconds(properties.maxLifetimeSeconds))
    }

    override fun findSession(tokenHash: String): SessionRecord? {
        val raw = redisTemplate.opsForValue().get(SessionRedisKeys.sessionKey(tokenHash)) ?: return null
        val record = runCatching { objectMapper.readValue(raw, SessionRecord::class.java) }.getOrNull() ?: return null
        if (clock.millis() >= record.maxExpireAt) {
            deleteSession(tokenHash)
            return null
        }
        return record
    }

    override fun touchSession(tokenHash: String, updated: SessionRecord) {
        val remaining = updated.maxExpireAt - clock.millis()
        if (remaining <= 0L) {
            deleteSession(tokenHash)
            return
        }
        val ttlMillis = minOf(properties.ttlSeconds * 1_000L, remaining)
        val json = objectMapper.writeValueAsString(updated)
        redisTemplate.opsForValue().set(SessionRedisKeys.sessionKey(tokenHash), json, Duration.ofMillis(ttlMillis))
    }

    override fun deleteSession(tokenHash: String) {
        val key = SessionRedisKeys.sessionKey(tokenHash)
        val raw = redisTemplate.opsForValue().get(key)
        redisTemplate.delete(key)
        if (raw != null) {
            runCatching { objectMapper.readValue(raw, SessionRecord::class.java) }.getOrNull()?.let { record ->
                redisTemplate.opsForHash<String, String>()
                    .delete(SessionRedisKeys.userSessionsKey(record.userCode), record.sessionId)
            }
        }
    }

    override fun listUserSessions(userCode: String): List<SessionRecord> {
        val userKey = SessionRedisKeys.userSessionsKey(userCode)
        val entries = redisTemplate.opsForHash<String, String>().entries(userKey)
        if (entries.isEmpty()) return emptyList()
        val now = clock.millis()
        val staleSessionIds = mutableListOf<Any>()
        val active = mutableListOf<SessionRecord>()
        entries.forEach { (sid, tokenHash) ->
            val raw = redisTemplate.opsForValue().get(SessionRedisKeys.sessionKey(tokenHash))
            val record = raw?.let { runCatching { objectMapper.readValue(it, SessionRecord::class.java) }.getOrNull() }
            if (record == null || now >= record.maxExpireAt) {
                redisTemplate.delete(SessionRedisKeys.sessionKey(tokenHash))
                staleSessionIds.add(sid)
            } else {
                active.add(record)
            }
        }
        if (staleSessionIds.isNotEmpty()) {
            redisTemplate.opsForHash<String, String>().delete(userKey, *staleSessionIds.toTypedArray())
        }
        return active.sortedByDescending { it.loginAt }
    }

    override fun kickSession(userCode: String, sessionId: String): Boolean {
        val userKey = SessionRedisKeys.userSessionsKey(userCode)
        val hashOps = redisTemplate.opsForHash<String, String>()
        val tokenHash = hashOps.get(userKey, sessionId) ?: return false
        redisTemplate.delete(SessionRedisKeys.sessionKey(tokenHash))
        hashOps.delete(userKey, sessionId)
        return true
    }

    override fun kickAllSessions(userCode: String): Int {
        val userKey = SessionRedisKeys.userSessionsKey(userCode)
        val tokenHashes = redisTemplate.opsForHash<String, String>().values(userKey)
        if (tokenHashes.isNotEmpty()) {
            redisTemplate.delete(tokenHashes.map { SessionRedisKeys.sessionKey(it) })
        }
        redisTemplate.delete(listOf(userKey, SessionRedisKeys.userAuthzKey(userCode)))
        return tokenHashes.size
    }

    override fun saveUserAuthz(snapshot: UserAuthzSnapshot) {
        val json = objectMapper.writeValueAsString(snapshot)
        redisTemplate.opsForValue().set(
            SessionRedisKeys.userAuthzKey(snapshot.userCode),
            json,
            Duration.ofSeconds(properties.authzCacheTtlSeconds),
        )
    }

    override fun getUserAuthz(userCode: String): UserAuthzSnapshot? {
        val raw = redisTemplate.opsForValue().get(SessionRedisKeys.userAuthzKey(userCode)) ?: return null
        return runCatching { objectMapper.readValue(raw, UserAuthzSnapshot::class.java) }.getOrNull()
    }

    override fun evictUserAuthz(userCode: String) {
        redisTemplate.delete(SessionRedisKeys.userAuthzKey(userCode))
    }

    override fun evictUsersAuthz(userCodes: Collection<String>) {
        if (userCodes.isEmpty()) return
        redisTemplate.delete(userCodes.map { SessionRedisKeys.userAuthzKey(it) })
    }

    override fun isLoginLocked(username: String): Boolean {
        val raw = redisTemplate.opsForValue().get(SessionRedisKeys.loginFailKey(username)) ?: return false
        val count = raw.toIntOrNull() ?: 0
        return count >= properties.loginFailMaxAttempts
    }

    override fun recordLoginFailure(username: String): Int {
        val key = SessionRedisKeys.loginFailKey(username)
        val count = (redisTemplate.opsForValue().increment(key) ?: 1L).toInt()
        redisTemplate.expire(key, Duration.ofSeconds(properties.loginFailLockSeconds))
        return count
    }

    override fun clearLoginFailure(username: String) {
        redisTemplate.delete(SessionRedisKeys.loginFailKey(username))
    }
}
