package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.Spu
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySpuRepository : InMemoryRepository<Spu>(), SpuRepository {

    override fun findBySpuCode(spuCode: String): Spu? =
        store.values.find { it.spuCode == spuCode }

    override fun existsBySpuCode(spuCode: String): Boolean =
        store.values.any { it.spuCode == spuCode }

    override fun findBySpuCodeIn(spuCodes: List<String>): List<Spu> {
        val codes = spuCodes.toSet()
        return store.values.filter { it.spuCode in codes }.toList()
    }
}
