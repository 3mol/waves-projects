package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.TransferFulfillment

interface TransferFulfillmentRepository : Repository<TransferFulfillment, Long> {

    fun findByCode(code: String): TransferFulfillment?

    fun existsByCode(code: String): Boolean

    /** 箱号全局唯一（跨履约，INV-F3；DB 唯一索引兜底） */
    fun existsBoxCode(boxCode: String): Boolean

    fun findByBoxCode(boxCode: String): TransferFulfillment?

    fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment>
}
