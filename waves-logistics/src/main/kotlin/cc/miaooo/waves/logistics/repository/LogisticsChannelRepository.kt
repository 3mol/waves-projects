package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.LogisticsChannel

interface LogisticsChannelRepository : Repository<LogisticsChannel, Long> {

    fun findByCode(code: String): LogisticsChannel?

    fun existsByCode(code: String): Boolean
}
