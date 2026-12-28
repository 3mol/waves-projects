package cc.miaooo.waves.ordersync.secret.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig

interface LocalShopSecretConfigRepository : Repository<LocalShopSecretConfig, Long> {
    fun findByShopCode(shopCode: String): LocalShopSecretConfig?
    fun clear()
}
