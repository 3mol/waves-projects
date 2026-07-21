package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.Supplier
import cc.miaooo.waves.purchase.repository.SupplierRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSupplierRepositoryInner : JpaRepository<Supplier, Long> {
    fun findByCode(code: String): Supplier?
    fun existsByCode(code: String): Boolean
}

@Repository
@Profile("db")
class JpaSupplierRepositoryAdapter(
    private val inner: JpaSupplierRepositoryInner,
) : SupplierRepository {

    override fun save(entity: Supplier): Supplier = inner.save(entity)
    override fun findById(id: Long): Supplier? = inner.findById(id).orElse(null)
    override fun findAll(): List<Supplier> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Supplier> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): Supplier? = inner.findByCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)
}
