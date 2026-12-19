package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface ReceiveOrderRepository : Repository<ReceiveOrder, Long> {

    fun findByCode(code: String): ReceiveOrder?

    fun existsByCode(code: String): Boolean

    fun findByStatusIn(statuses: List<ReceiveOrderStatus>, pageable: Pageable): Page<ReceiveOrder>

    fun countByStatus(status: ReceiveOrderStatus): Long

    /** 关联了任一给定采购单的已确认收货单（含明细，按创建先后升序），用于到仓成本尾差吸收与附加费补录切分。 */
    fun findConfirmedByPurchaseOrderCodes(purchaseOrderCodes: Collection<String>): List<ReceiveOrder>
}
