package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.transfer.entity.TransferOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTransferOrderRepository : InMemoryRepository<TransferOrder>(), TransferOrderRepository {

    override fun findByCode(code: String): TransferOrder? =
        store.values.find { it.transferOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.transferOrderCode == code }
}
