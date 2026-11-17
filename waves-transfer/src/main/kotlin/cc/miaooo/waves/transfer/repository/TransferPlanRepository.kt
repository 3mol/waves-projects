package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.transfer.entity.TransferPlan

interface TransferPlanRepository : Repository<TransferPlan, Long> {

    fun findByCode(code: String): TransferPlan?

    fun existsByCode(code: String): Boolean

    /** 导入幂等（INV-P4；DB 唯一索引兜底） */
    fun existsByImportTaskCode(importTaskCode: String): Boolean

    fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan>
}
