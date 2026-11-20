package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import cc.miaooo.waves.transfer.entity.QuotaFlowKind
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.entity.WarehouseSkuKey

interface TransferOrderRepository : Repository<TransferOrder, Long> {

    fun findByCode(code: String): TransferOrder?

    fun existsByCode(code: String): Boolean

    fun findByStatuses(statuses: List<TransferStatus>): List<TransferOrder>

    /** 履约侧反查成员单（排除终态；C1-3 ① 显式跨聚合读，#44 使用） */
    fun findActiveByFulfillmentCode(fulfillmentCode: String): List<TransferOrder>

    fun findByPlanCode(planCode: String): List<TransferOrder>

    /** 列表状态筛选（页面契约四件套之一的服务端筛选）。 */
    fun findByStatusIn(statuses: List<TransferStatus>, pageable: Pageable): Page<TransferOrder>

    /** stats 端点用：按状态计数（领域页面契约四件套之一）。 */
    fun countByStatus(status: TransferStatus): Long

    /** stats 端点用：已确认且尚未组入履约单的数量（extra 指标 pendingFulfillment）。 */
    fun countByStatusAndFulfillmentCodeIsNull(status: TransferStatus): Long

    /**
     * 跨聚合读白名单（主文档 §8）：计划额度活跃占用投影
     * = Σ(单.净额度流水) 按 (toWarehouseCode, skuCode) 分组；DRAFT/CANCELLED 单净占用为 0。
     */
    fun sumActiveOccupationByPlan(planCode: String): Map<WarehouseSkuKey, Int> {
        val occupation = mutableMapOf<WarehouseSkuKey, Int>()
        findByPlanCode(planCode).forEach { order ->
            val net = order.quotaFlows.groupBy({ it.skuCode }) { flow ->
                when (flow.kind) {
                    QuotaFlowKind.OCCUPY -> flow.qty
                    QuotaFlowKind.REDUCE, QuotaFlowKind.RELEASE -> -flow.qty
                }
            }.mapValues { (_, v) -> v.sum() }
            net.forEach { (sku, qty) ->
                if (qty > 0) {
                    val key = WarehouseSkuKey(order.toWarehouseCode, sku)
                    occupation[key] = (occupation[key] ?: 0) + qty
                }
            }
        }
        return occupation
    }
}
