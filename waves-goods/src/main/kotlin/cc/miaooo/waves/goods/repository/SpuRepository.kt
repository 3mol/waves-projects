package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Spu

interface SpuRepository : Repository<Spu, Long> {

    fun findBySpuCode(spuCode: String): Spu?

    fun existsBySpuCode(spuCode: String): Boolean

    fun findBySpuCodeIn(spuCodes: List<String>): List<Spu>

    /** 模糊检索（spuCode/name 忽略大小写 contains），limit 截断；空 keyword 返回前 limit 条。 */
    fun searchByKeyword(keyword: String, limit: Int): List<Spu>
}
