package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.Box

interface BoxRepository : Repository<Box, Long> {

    fun findByCode(code: String): Box?
}
