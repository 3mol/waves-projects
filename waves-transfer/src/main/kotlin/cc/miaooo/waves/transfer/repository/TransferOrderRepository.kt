package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.TransferOrder

interface TransferOrderRepository : Repository<TransferOrder, Long> {

    fun findByCode(code: String): TransferOrder?

    fun existsByCode(code: String): Boolean
}
