package cc.miaooo.waves.transfer.repository.jpa

import cc.miaooo.waves.transfer.entity.Box
import cc.miaooo.waves.transfer.repository.BoxRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaBoxRepositoryInner : JpaRepository<Box, Long> {
    fun findByBoxCode(code: String): Box?
}

@Repository
@Profile("db")
class JpaBoxRepositoryAdapter(
    private val inner: JpaBoxRepositoryInner,
) : BoxRepository {

    override fun save(entity: Box): Box = inner.save(entity)

    override fun findById(id: Long): Box? = inner.findById(id).orElse(null)

    override fun findAll(): List<Box> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Box> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): Box? = inner.findByBoxCode(code)
}
