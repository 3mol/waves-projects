package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PurchaseReturnRepository : Repository<PurchaseReturn, Long> {

    fun findByCode(code: String): PurchaseReturn?

    fun existsByCode(code: String): Boolean

    fun findByStatusIn(statuses: List<PurchaseReturnStatus>, pageable: Pageable): Page<PurchaseReturn>

    fun countByStatus(status: PurchaseReturnStatus): Long
}
