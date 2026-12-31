package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.FreightTemplate

interface FreightTemplateRepository : Repository<FreightTemplate, Long> {

    fun findByCode(code: String): FreightTemplate?

    fun existsByCode(code: String): Boolean

    fun existsByChannelAndZone(channelCode: String, destinationZone: String): Boolean

    fun listByChannel(channelCode: String): List<FreightTemplate>

    fun findByChannelAndZone(channelCode: String, destinationZone: String): FreightTemplate?
}
