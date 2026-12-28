package cc.miaooo.waves.ordersync.secret.repository.jpa

import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig
import cc.miaooo.waves.ordersync.secret.repository.LocalShopSecretConfigRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaLocalShopSecretConfigRepositoryInner : JpaRepository<LocalShopSecretConfig, Long> {
    fun findByShopCode(shopCode: String): LocalShopSecretConfig?
}

@Repository
@Profile("db")
class JpaLocalShopSecretConfigRepositoryAdapter(
    private val inner: JpaLocalShopSecretConfigRepositoryInner,
) : LocalShopSecretConfigRepository {

    override fun save(entity: LocalShopSecretConfig): LocalShopSecretConfig = inner.save(entity)
    override fun findById(id: Long): LocalShopSecretConfig? = inner.findById(id).orElse(null)
    override fun findAll(): List<LocalShopSecretConfig> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<LocalShopSecretConfig> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCode(shopCode: String): LocalShopSecretConfig? =
        inner.findByShopCode(shopCode.trim().uppercase())

    override fun clear() {
        inner.deleteAllInBatch()
    }
}
