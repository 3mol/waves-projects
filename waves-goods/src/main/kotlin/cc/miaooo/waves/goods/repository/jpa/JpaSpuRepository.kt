package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.Spu
import cc.miaooo.waves.goods.repository.SpuRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSpuRepositoryInner : JpaRepository<Spu, Long> {
    fun findBySpuCode(spuCode: String): Spu?
    fun existsBySpuCode(spuCode: String): Boolean
    fun findBySpuCodeIn(spuCodes: Collection<String>): List<Spu>
}

@Repository
@Profile("db")
class JpaSpuRepositoryAdapter(
    private val inner: JpaSpuRepositoryInner,
) : SpuRepository {

    override fun save(entity: Spu): Spu = inner.save(entity)

    override fun findById(id: Long): Spu? = inner.findById(id).orElse(null)

    override fun findAll(): List<Spu> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Spu> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findBySpuCode(spuCode: String): Spu? = inner.findBySpuCode(spuCode)

    override fun existsBySpuCode(spuCode: String): Boolean = inner.existsBySpuCode(spuCode)

    override fun findBySpuCodeIn(spuCodes: List<String>): List<Spu> = inner.findBySpuCodeIn(spuCodes)
}
