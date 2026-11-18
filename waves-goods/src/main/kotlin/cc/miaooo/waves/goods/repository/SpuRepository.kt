package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Spu

interface SpuRepository : Repository<Spu, Long> {

    fun findBySpuCode(spuCode: String): Spu?

    fun existsBySpuCode(spuCode: String): Boolean

    fun findBySpuCodeIn(spuCodes: List<String>): List<Spu>
}
