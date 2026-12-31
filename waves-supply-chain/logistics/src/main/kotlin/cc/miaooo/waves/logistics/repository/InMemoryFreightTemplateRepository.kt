package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.FreightTemplate
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryFreightTemplateRepository : InMemoryRepository<FreightTemplate>(), FreightTemplateRepository {

    override fun findByCode(code: String): FreightTemplate? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }

    override fun existsByChannelAndZone(channelCode: String, destinationZone: String): Boolean =
        store.values.any { it.channelCode == channelCode && it.destinationZone == destinationZone }

    override fun listByChannel(channelCode: String): List<FreightTemplate> =
        store.values.filter { it.channelCode == channelCode }.toList()

    override fun findByChannelAndZone(channelCode: String, destinationZone: String): FreightTemplate? =
        store.values.find { it.channelCode == channelCode && it.destinationZone == destinationZone }
}
