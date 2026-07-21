package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.repository.PackageRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaPackageRepositoryInner : JpaRepository<Package, Long> {
    fun findByPackageCode(code: String): Package?
    fun existsByPackageCode(code: String): Boolean
    fun findByFulfillmentOrderCode(fulfillmentOrderCode: String): List<Package>
}

@Repository
@Profile("db")
class JpaPackageRepositoryAdapter(
    private val inner: JpaPackageRepositoryInner,
) : PackageRepository {

    override fun save(entity: Package): Package = inner.save(entity)

    override fun findById(id: Long): Package? = inner.findById(id).orElse(null)

    override fun findAll(): List<Package> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Package> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): Package? = inner.findByPackageCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByPackageCode(code)

    override fun listByFulfillmentCode(fulfillmentOrderCode: String): List<Package> =
        inner.findByFulfillmentOrderCode(fulfillmentOrderCode)
}
