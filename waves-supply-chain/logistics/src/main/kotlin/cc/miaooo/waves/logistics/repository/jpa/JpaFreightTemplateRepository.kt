package cc.miaooo.waves.logistics.repository.jpa

import cc.miaooo.waves.logistics.entity.FreightTemplate
import cc.miaooo.waves.logistics.repository.FreightTemplateRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaFreightTemplateRepositoryInner : JpaRepository<FreightTemplate, Long> {
    fun findByCode(code: String): FreightTemplate?
    fun existsByCode(code: String): Boolean
    fun existsByChannelCodeAndDestinationZone(channelCode: String, destinationZone: String): Boolean
    fun findByChannelCode(channelCode: String): List<FreightTemplate>
    fun findByChannelCodeAndDestinationZone(channelCode: String, destinationZone: String): FreightTemplate?
}

@Repository
@Profile("db")
class JpaFreightTemplateRepositoryAdapter(
    private val inner: JpaFreightTemplateRepositoryInner,
) : FreightTemplateRepository {

    override fun save(entity: FreightTemplate): FreightTemplate = inner.save(entity)

    override fun findById(id: Long): FreightTemplate? = inner.findById(id).orElse(null)

    override fun findAll(): List<FreightTemplate> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<FreightTemplate> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): FreightTemplate? = inner.findByCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)

    override fun existsByChannelAndZone(channelCode: String, destinationZone: String): Boolean =
        inner.existsByChannelCodeAndDestinationZone(channelCode, destinationZone)

    override fun listByChannel(channelCode: String): List<FreightTemplate> =
        inner.findByChannelCode(channelCode)

    override fun findByChannelAndZone(channelCode: String, destinationZone: String): FreightTemplate? =
        inner.findByChannelCodeAndDestinationZone(channelCode, destinationZone)
}
