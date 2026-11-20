package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.TransferPlan
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface TransferPlanRepository : Repository<TransferPlan, Long> {

    fun findByCode(code: String): TransferPlan?

    fun existsByCode(code: String): Boolean

    /** 导入幂等（INV-P4；DB 唯一索引兜底） */
    fun existsByImportTaskCode(importTaskCode: String): Boolean

    fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan>

    /** 列表状态筛选（页面契约四件套之一）。 */
    fun findByStatusIn(statuses: List<TransferPlanStatus>, pageable: Pageable): Page<TransferPlan>

    /** stats 端点用（四件套之二）。 */
    fun countByStatus(status: TransferPlanStatus): Long
}
