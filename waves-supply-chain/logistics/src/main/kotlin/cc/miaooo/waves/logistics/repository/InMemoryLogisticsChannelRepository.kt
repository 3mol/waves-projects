package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.LogisticsChannel
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryLogisticsChannelRepository : InMemoryRepository<LogisticsChannel>(), LogisticsChannelRepository {

    override fun findByCode(code: String): LogisticsChannel? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }
}
