package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.transfer.entity.TransferFulfillment
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTransferFulfillmentRepository : InMemoryRepository<TransferFulfillment>(), TransferFulfillmentRepository {

    override fun findByCode(code: String): TransferFulfillment? =
        store.values.find { it.fulfillmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.fulfillmentCode == code }

    override fun existsBoxCode(boxCode: String): Boolean =
        store.values.any { f -> f.boxes.any { it.boxCode == boxCode } }

    override fun findByBoxCode(boxCode: String): TransferFulfillment? =
        store.values.find { f -> f.boxes.any { it.boxCode == boxCode } }

    override fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment> =
        store.values.filter { it.status in statuses }
}
