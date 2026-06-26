package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.Package

interface PackageRepository : Repository<Package, Long> {

    fun findByCode(code: String): Package?

    fun existsByCode(code: String): Boolean

    fun listByFulfillmentCode(fulfillmentOrderCode: String): List<Package>
}
