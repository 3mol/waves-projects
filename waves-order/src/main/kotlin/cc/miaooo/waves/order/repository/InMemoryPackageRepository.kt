package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.Package
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPackageRepository : InMemoryRepository<Package>(), PackageRepository {

    override fun findByCode(code: String): Package? =
        store.values.find { it.packageCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.packageCode == code }

    override fun listByFulfillmentCode(fulfillmentOrderCode: String): List<Package> =
        store.values.filter { it.fulfillmentOrderCode == fulfillmentOrderCode }.toList()
}
