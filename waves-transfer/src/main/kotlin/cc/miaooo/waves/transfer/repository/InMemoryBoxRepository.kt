package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.transfer.entity.Box
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryBoxRepository : InMemoryRepository<Box>(), BoxRepository {

    override fun findByCode(code: String): Box? =
        store.values.find { it.boxCode == code }
}
