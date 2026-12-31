package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.TransferFulfillment
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface TransferFulfillmentRepository : Repository<TransferFulfillment, Long> {

    fun findByCode(code: String): TransferFulfillment?

    fun existsByCode(code: String): Boolean

    /** 箱号全局唯一（跨履约，INV-F3；DB 唯一索引兜底） */
    fun existsBoxCode(boxCode: String): Boolean

    fun findByBoxCode(boxCode: String): TransferFulfillment?

    fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment>

    /** 列表状态筛选（页面契约四件套之一）。 */
    fun findByStatusIn(statuses: List<TransferFulfillmentStatus>, pageable: Pageable): Page<TransferFulfillment>

    /** stats 端点用（四件套之二）。 */
    fun countByStatus(status: TransferFulfillmentStatus): Long
}
