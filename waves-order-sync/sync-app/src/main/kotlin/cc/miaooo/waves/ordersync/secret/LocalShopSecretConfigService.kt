package cc.miaooo.waves.ordersync.secret

import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.common.secret.ShopSecretSnapshot
import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig
import cc.miaooo.waves.ordersync.secret.repository.LocalShopSecretConfigRepository
import cc.miaooo.waves.ordersync.spi.ShopSecretConfigProvider
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.concurrent.ConcurrentHashMap

/**
 * 店铺多态凭证本地只读镜像服务：
 * - 消费 Kafka `ShopSecretConfigChanged` 幂等 Upsert `local_shop_secret_config`；
 * - 实现 [ShopSecretConfigProvider] 端口，启动后首次读取懒加载进内存热缓存，变更提交后实时更新，
 *   保持 `waves-order-sync` 与 `waves-base` 100% Kafka 异步解耦。
 */
@Service
@Transactional
class LocalShopSecretConfigService @Autowired constructor(
    private val repository: LocalShopSecretConfigRepository,
    private val objectMapper: ObjectMapper,
) : ShopSecretConfigProvider {

    constructor(repository: LocalShopSecretConfigRepository) : this(repository, jacksonObjectMapper())

    private val log = LoggerFactory.getLogger(javaClass)
    private val cache = ConcurrentHashMap<String, ShopSecretSnapshot>()

    @Volatile
    private var loaded: Boolean = false
    private val loadLock = Any()

    @Transactional(readOnly = true)
    override fun listAll(): List<ShopSecretSnapshot> {
        ensureLoaded()
        return cache.values.sortedBy { it.shopCode }
    }

    @Transactional(readOnly = true)
    override fun findByShopCode(shopCode: String): ShopSecretSnapshot? {
        val normalized = shopCode.trim().uppercase()
        if (normalized.isEmpty()) return null
        ensureLoaded()
        return cache[normalized]
    }

    @Transactional(readOnly = true)
    override fun refreshNow() {
        synchronized(loadLock) {
            reloadCacheLocked()
        }
    }

    fun handleSecretConfigChanged(event: ShopSecretConfigChanged) {
        val payload = event.payload
        val shopCode = payload.shopCode.trim().uppercase()
        if (shopCode.isEmpty()) {
            log.warn("忽略缺少 shopCode 的 ShopSecretConfigChanged 事件: eventId={}", event.eventId)
            return
        }
        val entity = repository.findByShopCode(shopCode) ?: LocalShopSecretConfig().apply {
            this.shopCode = shopCode
        }
        entity.shopName = payload.shopName.trim()
        entity.salesPlatform = payload.salesPlatform
        entity.status = payload.status
        entity.authorized = payload.secretConfig.authorized
        entity.secretConfigJson = if (!payload.secretConfig.authorized && payload.secretConfig.secret == null) {
            null
        } else {
            objectMapper.writeValueAsString(payload.secretConfig)
        }
        repository.save(entity)

        val snapshot = ShopSecretSnapshot(
            shopCode = shopCode,
            shopName = entity.shopName,
            salesPlatform = entity.salesPlatform,
            status = entity.status,
            secretConfig = payload.secretConfig,
        )
        val updateCache: () -> Unit = {
            cache[shopCode] = snapshot
            loaded = true
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        updateCache()
                    }
                },
            )
        } else {
            updateCache()
        }

        log.info(
            "已同步店铺凭证镜像: shop={}, platform={}, status={}, authorized={}, secretType={}",
            shopCode,
            entity.salesPlatform,
            entity.status,
            entity.authorized,
            payload.secretConfig.secret?.secretType,
        )
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(loadLock) {
            if (!loaded) {
                reloadCacheLocked()
            }
        }
    }

    private fun reloadCacheLocked() {
        cache.clear()
        for (entity in repository.findAll()) {
            val snapshot = toSnapshot(entity) ?: continue
            cache[snapshot.shopCode] = snapshot
        }
        loaded = true
    }

    private fun toSnapshot(entity: LocalShopSecretConfig): ShopSecretSnapshot? {
        val code = entity.shopCode.trim().uppercase()
        if (code.isEmpty()) return null
        val parsed = entity.secretConfigJson?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { objectMapper.readValue(raw, ShopSecretConfig::class.java) }
                .onFailure {
                    log.warn(
                        "解析本地店铺凭证镜像失败，按未授权处理: shop={}, err={}",
                        code,
                        it.message,
                    )
                }
                .getOrNull()
        } ?: ShopSecretConfig(authorized = false, secret = null)
        return ShopSecretSnapshot(
            shopCode = code,
            shopName = entity.shopName,
            salesPlatform = entity.salesPlatform,
            status = entity.status,
            secretConfig = parsed,
        )
    }
}
