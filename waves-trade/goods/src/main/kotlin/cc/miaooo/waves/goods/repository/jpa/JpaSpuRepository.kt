package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.Spu
import cc.miaooo.waves.goods.repository.SpuRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSpuRepositoryInner : JpaRepository<Spu, Long> {
    fun findBySpuCode(spuCode: String): Spu?
    fun existsBySpuCode(spuCode: String): Boolean
    fun findBySpuCodeIn(spuCodes: Collection<String>): List<Spu>
    fun findBySpuCodeContainingIgnoreCaseOrNameContainingIgnoreCase(
        spuCodeKeyword: String,
        nameKeyword: String,
        pageable: Pageable,
    ): Page<Spu>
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

    override fun searchByKeyword(keyword: String, limit: Int): List<Spu> {
        val kw = keyword.trim()
        // 空 keyword 走分页全量的前 limit 条，与 InMemory 实现语义一致
        if (kw.isEmpty()) return inner.findAll(PageRequest.of(0, limit)).content
        return inner.findBySpuCodeContainingIgnoreCaseOrNameContainingIgnoreCase(
            kw, kw, PageRequest.of(0, limit),
        ).content
    }
}
