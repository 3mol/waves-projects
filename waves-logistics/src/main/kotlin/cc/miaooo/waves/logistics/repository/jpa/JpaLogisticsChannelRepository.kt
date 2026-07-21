package cc.miaooo.waves.logistics.repository.jpa

import cc.miaooo.waves.logistics.entity.LogisticsChannel
import cc.miaooo.waves.logistics.repository.LogisticsChannelRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaLogisticsChannelRepositoryInner : JpaRepository<LogisticsChannel, Long> {
    fun findByCode(code: String): LogisticsChannel?
    fun existsByCode(code: String): Boolean
}

@Repository
@Profile("db")
class JpaLogisticsChannelRepositoryAdapter(
    private val inner: JpaLogisticsChannelRepositoryInner,
) : LogisticsChannelRepository {

    override fun save(entity: LogisticsChannel): LogisticsChannel = inner.save(entity)

    override fun findById(id: Long): LogisticsChannel? = inner.findById(id).orElse(null)

    override fun findAll(): List<LogisticsChannel> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<LogisticsChannel> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): LogisticsChannel? = inner.findByCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)
}
